"""Run sequential latency measurements on frozen synthetic catalogs, separate from quality."""
import argparse
import csv
import http.client
import json
import os
import platform
import secrets
import shutil
import socket
import statistics as stats
import subprocess
import sys
import tempfile
import threading
import time
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

import uvicorn
from recommendation_data import ROOT, INPUT, OUTPUT, frozen, universe

MODELS = ("knowledge-based-v1", "adaptive-v2")
FAST = dict(price="0.203395756725", duration="0.738491169925", history="0.05811307335")
KEY = secrets.token_hex(32)
os.environ["INTERNAL_API_KEY"] = KEY
sys.path.insert(0, str(ROOT / "ai/recommendation"))
import main as engine


def quantile(samples, p):
    values = sorted(samples)
    x = (len(values) - 1) * p
    i = int(x)
    return values[i] + (x-i) * (values[min(i+1, len(values)-1)] - values[i])


def java_workflow(port, folder):
    # Use the project's own resolved Maven test class path, without changing its pom or sources.
    target = ROOT / "services/backend/target"
    report = next((target / "surefire-reports").glob("TEST-*.DirectRecommendationIntegrationTest.xml"))
    cp = ET.parse(report).find(".//property[@name='java.class.path']").get("value")
    cp = os.pathsep.join(p for p in cp.split(os.pathsep) if p)
    home = Path(os.environ["JAVA_HOME"]) / "bin" if "JAVA_HOME" in os.environ else Path(shutil.which("javac")).parent
    java = str(home / "java")
    source = ROOT / "scripts/tests/WorkflowBenchmark.java"
    cpfile = folder / "args"
    cpfile.write_text('-cp "' + (str(folder) + os.pathsep + cp).replace("\\", "/") + '"', encoding="utf-8")
    subprocess.run([str(home / "javac"), "@args", "-proc:none", "-encoding", "UTF-8", "-d", ".", str(source)],
                   cwd=folder, check=True)
    subprocess.run([java, "@args", "-Dapi.version=1.44", "-Duser.timezone=Asia/Ho_Chi_Minh",
                    "com.petcare.platform.ai.service.WorkflowBenchmark", str(port), str(INPUT), "workflow.csv"],
                   cwd=folder, check=True, env=dict(os.environ, JWT_SECRET=secrets.token_hex(48)))
    version = subprocess.check_output([java, "--version"], text=True).splitlines()[0]
    return version, list(csv.reader((folder / "workflow.csv").read_text().splitlines()))


def measure(inputs, integrated):
    measurements = defaultdict(list)
    sizes = {}
    version = None
    with socket.socket() as sock, tempfile.TemporaryDirectory() as temp:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
        server = uvicorn.Server(uvicorn.Config(engine.app, log_level="error", access_log=False))
        worker = threading.Thread(target=server.run, kwargs={"sockets": [sock]}, daemon=True)
        worker.start()
        try:
            while not server.started:
                if not worker.is_alive():
                    raise RuntimeError("Local Uvicorn failed to start")
                time.sleep(0.02)
            for layer in ("python", "http"):
                for req in inputs:
                    size = len(req["catalog"])
                    bodies = [dict(req, modelVersion=model, includeDiagnostics=True, **({"weights": FAST} if v else {}))
                              for v, model in enumerate(MODELS)]
                    dtos = [engine.RecommendRequest.model_validate(body) for body in bodies]
                    pool = engine.generate_plans(dtos[0])
                    sizes[size] = len(pool.plans), len(pool.candidates)
                    assert sizes[size] == (len(universe(req, False)), len(universe(req)))
                    buffers = [json.dumps(body, separators=(",", ":")).encode() for body in bodies]
                    headers = {"Content-Type": "application/json", "X-Internal-Key": KEY}
                    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=30)
                    for n in range(-10, 100):
                        for v in (n % 2, 1 - n % 2):
                            start = time.perf_counter_ns()
                            if layer == "python":
                                data = engine.rank(dtos[v])
                            else:
                                conn.request("POST", "/recommend", buffers[v], headers)
                                response = conn.getresponse()
                                raw = response.read()
                            elapsed = time.perf_counter_ns() - start
                            if layer == "http":
                                assert response.status == 200
                                data = json.loads(raw)
                            assert data["modelVersion"] == MODELS[v] and data["candidateCount"] == sizes[size][1]
                            if n >= 0:
                                measurements[layer, size, f"V{v+1}"].append(elapsed)
                    conn.close()
                    print(layer, size, sizes[size], flush=True)
            if integrated:
                version, rows = java_workflow(port, Path(temp))
                for size, count, model, n, ns in rows:
                    results = measurements["workflow", int(size), model]
                    assert int(count) == sizes[int(size)][1] and int(n) == len(results)
                    results.append(int(ns))
        finally:
            server.should_exit = True
            worker.join(timeout=15)
    assert len(measurements) == (3 if integrated else 2) * 2 * len(inputs)
    with (OUTPUT / "performance_results.csv").open("w", newline="", encoding="utf-8") as summary, \
            (OUTPUT / "performance_samples.csv").open("w", newline="", encoding="utf-8") as raw:
        w, r = csv.writer(summary), csv.writer(raw)
        w.writerow("layer,size,generated,eligible,version,n,mean_ms,p50_ms,p95_ms,p99_ms,min_ms,max_ms,sd_ms".split(","))
        r.writerow(["layer", "size", "version", "pair", "order", "ns"])
        for (layer, size, model), timings in measurements.items():
            assert len(timings) == 100
            for i, t in enumerate(timings):
                r.writerow([layer, size, model, i, 1 if model == f"V{i%2+1}" else 2, t])
            ms = [t/1e6 for t in timings]
            values = [stats.mean(ms), *(quantile(ms, p) for p in (.5, .95, .99)), min(ms), max(ms), stats.stdev(ms)]
            w.writerow([layer, size, *sizes[size], model, len(ms), *(round(x, 6) for x in values)])
    env = dict(python=platform.python_version(), java=version, system=platform.system(), arch=platform.machine(),
               uvicorn=uvicorn.__version__, warmup=10, measurements=100)
    if os.name == "nt":
        for name, query in [("cpu", "(Get-CimInstance Win32_Processor).Name"),
                            ("ram_bytes", "(Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory")]:
            env[name] = subprocess.check_output(["powershell.exe", "-NoProfile", "-Command", query], text=True).strip()
    (OUTPUT / "environment.json").write_text(json.dumps(env, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--java", action="store_true", help="Start isolated PostgreSQL and RabbitMQ via Testcontainers")
    measure(frozen()["performance"], parser.parse_args().java)
