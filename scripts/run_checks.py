"""Chạy từ gốc dự án với Python 3.11. Xem docs/kiem-thu.md."""
import argparse
from contextlib import contextmanager
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
LOGS = ROOT / "logs" / "kiem-thu"
WIN = sys.platform == "win32"
MAVEN = ROOT / "services/backend" / ("mvnw.cmd" if WIN else "mvnw")
DOCKER = ["docker", "compose"]
failures = []


def run(name, cmd, *, cwd=ROOT, env=None, timeout=None):
    log = LOGS / (name + ".log")
    print("Đang chạy", name, flush=True)
    with log.open("wb") as output:
        result = subprocess.run(cmd, cwd=cwd, env=env, stdout=output, stderr=subprocess.STDOUT, timeout=timeout)
    if result.returncode:
        failures.append(name)
        print("LỖI", name, "– xem", log, flush=True)
    else:
        print("ĐẠT", name, flush=True)


def wait_url(url):
    for _ in range(60):
        try:
            with urlopen(url, timeout=3) as response:
                if response.status == 200:
                    return
        except OSError:
            time.sleep(1)
    raise RuntimeError("Không thể kết nối " + url)


@contextmanager
def live_services():
    # Chỉ mở cổng tạm trên máy này. Các bài Java dùng tài khoản và lịch trong Testcontainers.
    env = os.environ.copy()
    ids = []
    try:
        for name, port in [("agent", 8001), ("recommendation", 8004), ("rag", 8002)]:
            container = subprocess.check_output(DOCKER + ["run", "--rm", "-d", "--no-deps",
                "-p", f"127.0.0.1::{port}", "-e", "INTERNAL_API_KEY=petcare_agent_test_key",
                "ai-" + name], text=True).strip()
            ids.append(container)
            addr = subprocess.check_output(["docker", "port", container, f"{port}/tcp"], text=True).strip()
            env[f"PETCARE_TEST_{name.upper()}_URL"] = "http://" + addr
            wait_url("http://" + addr + "/health")
        yield env
    finally:
        for container in ids:
            subprocess.run(["docker", "stop", container], stdout=subprocess.DEVNULL, check=True)


def java(live):
    if WIN and not (Path(os.getenv("JAVA_HOME", "")) / "bin/java.exe").is_file():
        # Maven Wrapper trên Windows yêu cầu JAVA_HOME ngay cả khi java đã có trong PATH.
        settings = subprocess.check_output(["java", "-XshowSettings:properties", "-version"],
                                           stderr=subprocess.STDOUT, text=True, errors="replace")
        for line in settings.splitlines():
            if line.strip().startswith("java.home ="):
                os.environ["JAVA_HOME"] = line.split("=", 1)[1].strip()
                break
    for name in ["backend", "payment-service", "notification-service", "api-gateway"]:
        cwd = ROOT / "services" / name
        run(name, [str(MAVEN), "-f", str(cwd / "pom.xml"), "-B", "test"], cwd=MAVEN.parent)
    if live:
        with live_services() as env:
            run("ai-truc-tiep", [str(MAVEN), "-B", "-Dtest=LiveBookingAgentTest,LiveCareRagTest", "test"],
                cwd=MAVEN.parent, env=env)


def browser():
    edge = os.getenv("PETCARE_BROWSER") or shutil.which("chromium") or shutil.which("msedge") or (
        r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe")
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as profile:
        browser_process = subprocess.Popen([edge, "--headless=new", "--no-first-run", "--disable-gpu",
            "--disable-extensions", "--disable-sync", "--disable-background-networking",
            "--disable-background-timer-throttling", "--disable-renderer-backgrounding",
            "--remote-debugging-port=0", "--user-data-dir=" + profile, "about:blank"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        try:
            portfile = Path(profile) / "DevToolsActivePort"
            for _ in range(100):
                if portfile.is_file() and portfile.stat().st_size:
                    break
                time.sleep(0.2)
            port, endpoint = portfile.read_text().splitlines()[:2]
            env = dict(os.environ, PETCARE_CDP_PORT=port)
            run("dang-nhap", ["node", "scripts/check-web-login.mjs"], env=env, timeout=120)
            run("vai-tro", ["node", "scripts/check-workspaces.mjs"], env=env, timeout=240)
            run("trang-chu", ["node", "scripts/check-landing-actions.mjs"], env=env, timeout=240)
            vite = subprocess.Popen(["node", "node_modules/vite/bin/vite.js", "--host", "127.0.0.1",
                    "--port", "3002", "--strictPort"], cwd=ROOT / "web", stdout=subprocess.DEVNULL)
            try:
                wait_url("http://127.0.0.1:3002/")
                if vite.poll() is not None:
                    raise RuntimeError("Vite không khởi động được ở cổng 3002")
                run("dat-nhieu-dich-vu", ["node", "scripts/check-multi-service-booking.mjs",
                                          "http://127.0.0.1:3002"], env=env, timeout=240)
            finally:
                vite.terminate()
                vite.wait(timeout=15)
            # Đóng đúng phiên kiểm thử qua CDP để trình duyệt dọn tiến trình con.
            subprocess.run(["node", "-e", """
                const ws = new WebSocket(process.argv[1]);
                ws.onopen = () => ws.send(JSON.stringify({id:1,method:'Browser.close'}));
                setTimeout(() => process.exit(1), 5000).unref();
            """, f"ws://127.0.0.1:{port}{endpoint}"], check=True)
            browser_process.wait(timeout=30)
        finally:
            if browser_process.poll() is None:
                browser_process.kill()
                browser_process.wait(timeout=45)


def clients():
    run("web", ["node", "--test", *map(str, sorted((ROOT / "web/src").rglob("*.test.js")))])
    run("mobile-recommendation", ["node", "--test", "mobile/tests/recommendation.test.mjs"])
    for name in ("mobile-appointments", "mobile-presentation", "remember-login", "pet-species"):
        run(name, ["node", f"scripts/check-{name}.mjs"])
    run("vite", ["npm.cmd" if WIN else "npm", "run", "build"], cwd=ROOT / "web")
    run("expo", ["node", "node_modules/expo/bin/cli", "export", "--platform", "all",
        "--output-dir", ".expo-export"], cwd=ROOT / "mobile", env=dict(os.environ, CI="1"))


def services():
    run("docker", [sys.executable, "scripts/check-services.py"])
    for service in ("ai-agent", "ai-rag", "ai-recommendation"):
        run(service, DOCKER + ["exec", "-T", "-e", "PETCARE_TEST_RAG_CATALOG=1", service, "python",
                              "-m", "unittest", "discover", "-s", "tests"])
    for folder in ("scripts", "scripts/tests"):
        run(folder.replace("/", "-"), [sys.executable, "-m", "unittest", "discover", "-s", folder])
    if (ROOT / "TAI_KHOAN_KIEM_THU_AI.local.txt").is_file():
        run("khach-mo-phong", [sys.executable, "scripts/seed_ai_customers.py", "--verify"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live-ai", action="store_true", help="Gọi mô hình thật bằng dữ liệu giả, có dùng hạn mức API")
    parser.add_argument("--group", choices=["services", "clients", "browser", "java"])
    args = parser.parse_args()
    LOGS.mkdir(parents=True, exist_ok=True)
    os.chdir(ROOT)
    os.environ["PYTHONUTF8"] = "1"
    groups = {"services": services, "clients": clients, "browser": browser, "java": lambda: java(args.live_ai)}
    for name, function in groups.items():
        if args.group and args.group != name:
            continue
        try:
            function()
        except (OSError, RuntimeError, subprocess.SubprocessError) as error:
            failures.append(name)
            print("LỖI", name, error)
    print("Nhật ký tại", LOGS)
    if failures:
        sys.exit("Chưa đạt " + ", ".join(failures))


if __name__ == "__main__":
    main()
