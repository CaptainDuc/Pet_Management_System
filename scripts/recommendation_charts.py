"""Build offline figures and a standalone HTML reader from saved measurements."""
import argparse
import base64
import csv
import json
import math
import os
import subprocess
from html import escape
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

from recommendation_data import ALPHAS, DEFAULT, GROUPS, INPUT, OUTPUT, STEPS, frozen, sha

CHARTS = OUTPUT / "charts"
INK, MUTED, GRID, V1, V2, RED = "#102d42", "#455f70", "#dbe5e9", "#3156a1", "#007561", "#bd4225"
NAMES = dict(zip(GROUPS, ("Giá thấp", "Thời gian ngắn", "Dịch vụ quen")))
CODES = dict(zip(GROUPS, "PDH"))
LAYERS = dict(python="Python", http="HTTP FastAPI", workflow="Java Workflow")
MODELS = [(V1, "V1"), (V2, "V2")]
FIGURES = []


def rows(table):
    with (OUTPUT / (table+".csv")).open(encoding="utf-8", newline="") as stream:
        return list(csv.DictReader(stream))


def num(x, places=1):
    return f"{float(x):.{places}f}".replace(".", ",")


def pct(x, places=2):
    return num(float(x)*100, places)+"%"


class Plot:
    def __init__(self, slug, title, subtitle):
        self.name = f"{len(FIGURES)+1:02}-{slug}"
        self.title = title
        self.svg = ['<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="680" viewBox="0 0 1200 680" '
                    'font-family="Arial, sans-serif" role="img">', f"<title>{escape(title)}</title>"]
        self.box(0, 0, 1200, 680, "white")
        self.box(48, 34, 6, 71, V2)
        self.text(74, 62, title, 34, bold=True)
        self.text(75, 100, subtitle, 21, MUTED)

    def text(self, x, y, value, size=20, color=INK, anchor="start", bold=False):
        self.svg.append(f'<text x="{x:g}" y="{y:g}" text-anchor="{anchor}" fill="{color}" font-size="{size}" '
                        f'font-weight="{700 if bold else 400}">{escape(str(value))}</text>')

    def box(self, x, y, w, h, color):
        self.svg.append(f'<rect x="{x:g}" y="{y:g}" width="{w:g}" height="{h:g}" fill="{color}"/>')

    def line(self, x, y, x2, y2, color=GRID, width=1, dash="none"):
        self.svg.append(f'<line x1="{x:g}" y1="{y:g}" x2="{x2:g}" y2="{y2:g}" '
                        f'stroke="{color}" stroke-width="{width}" stroke-dasharray="{dash}"/>')

    def legend(self, labels, x=935, gap=105):
        for color, title in labels:
            self.box(x, 136, 20, 16, color)
            self.text(x+30, 151, title, 20, bold=True)
            x += gap

    def save(self, source):
        self.line(48, 623, 1152, 623)
        self.text(48, 656, f"PETCARE    /    3.0     •     Mô phỏng ngoại tuyến     /     Hình {self.name[:2]}", 17, MUTED)
        self.text(1152, 656, source+".csv", 17, MUTED, "end")
        self.svg.append("</svg>")
        self.content = "\n".join(self.svg)
        (CHARTS / (self.name+".svg")).write_bytes((self.content+"\n").encode())
        FIGURES.append(self)


def comparison(metric, title, profile=False):
    source = "metrics_by_profile" if profile else "metrics_by_feedback"
    series = [r for r in rows(source) if not profile or r["feedback"] == "10"]
    meta = "30 tình huống mỗi nhóm   ·   10 phản hồi" if profile else "90 tình huống tại mỗi mốc"
    p = Plot("nhom" if profile else metric, title, meta+"   ·   α = 0,10   ·   Phản hồi nhất quán")
    p.legend(MODELS)
    ratio = metric == "mrr3"
    p.text(48, 151, "MRR@3 (0–1)" if ratio else ("HR@"+metric[-1]+" (%)"), 20, MUTED)
    for tick in range(6):
        y = 530-65*tick
        p.line(112, y, 1150, y, GRID if tick else MUTED)
        p.text(94, y+7, num(tick/5) if ratio else 20*tick, 19, MUTED, "end")
    step = 1038/len(series)
    for i, r in enumerate(series):
        x = 112+(i+.5)*step
        for j, (color, model) in enumerate(MODELS):
            x0 = x + (j-.5)*83
            a = float(r[model.lower()+"_"+metric])
            h = 325*a
            p.box(x0-37, 530-h, 74, h, color)
            p.text(x0, 517-h, num(a, 3) if ratio else num(a*100), 20, color, "middle", True)
        p.text(x, 563, NAMES[r["group"]] if profile else r["feedback"], 22, anchor="middle", bold=True)
    p.text(630, 603, "Nhóm sở thích" if profile else "Số phản hồi đã học", 20, MUTED, "middle")
    p.save(source)


def matrix(noise=False):
    source = "robustness_results" if noise else "metrics_by_alpha"
    if noise:
        p = Plot("nhieu", "HR@1 khi lý do phản hồi bị thay ngẫu nhiên",
                 "10 phản hồi   ·   Trung bình 10 lần lặp × 90 tình huống   ·   Cùng chuỗi nhiễu giữa các α")
    else:
        p = Plot("alpha", "Tốc độ học và tỷ lệ đúng hạng nhất",
                 "90 tình huống   ·   Phản hồi nhất quán   ·   Mỗi cột V2 dùng một giá trị α")
    p.text(48, 151, "HR@1 (%)    ·    Độ đậm của ô V2 tăng từ 0 đến 100%", 20, MUTED)
    p.legend(MODELS)
    p.text(124, 208, "Nhiễu (%)" if noise else "Số phản hồi", 19, anchor="middle", bold=True)
    left, width = 205, 159
    for j, title in enumerate(["V1"] + ["V2 · α "+num(a, 2) for a in ALPHAS]):
        p.text(left+(j+.5)*width, 208, title, 19, V2 if j else V1, "middle", True)
    levels = (0, 10, 20, 30) if noise else STEPS
    height = 345/len(levels)
    base = rows("metrics_by_feedback")[0]["v1_hr1"]
    series = {(r["alpha"], int(r["noise_pct" if noise else "feedback"])): r["hr1" if noise else "v2_hr1"]
              for r in rows(source)}
    for i, n in enumerate(levels):
        y = 224+i*height
        p.text(125, y+height/2+6, n, 22, anchor="middle", bold=True)
        for j, value in enumerate([base] + [series[a, n] for a in ALPHAS]):
            t = float(value)
            shade = "rgb("+",".join(str(round(255-t*(255-v))) for v in (0, 71, 58))+")"
            p.box(left+j*width+2, y+2, width-4, height-4, shade if j else V1)
            p.text(left+(j+.5)*width, y+height/2+7, num(t*100, 2), 22, "white" if t >= .60 else INK, "middle", True)
    p.text(600, 604, "V1 giữ nguyên vì không học từ phản hồi. α mặc định của V2 bằng 0,10.", 19, MUTED, "middle")
    p.save(source)


def weights():
    seq = [r for r in rows("weights") if r["alpha"] == DEFAULT and r["old"] == GROUPS[0] and r["new"] == GROUPS[1]]
    p = Plot("trong-so", "Ba trọng số của V2 khi đổi từ giá sang thời gian",
             "α = 0,10   ·   10 phản hồi về giá, tiếp theo là 10 phản hồi về thời gian   ·   V1 giữ trọng số cố định")
    p.legend([("#925619", "Giá"), ("#087783", "Thời gian"), ("#774095", "Quen thuộc")], 624, 183)
    p.text(48, 151, "Trọng số (0–1)", 20, MUTED)
    for i in range(6):
        y = 534-68*i
        p.line(112, y, 1140, y)
        p.text(96, y+6, num(i/5), 19, MUTED, "end")
    p.line(622, 193, 622, 534, MUTED, 2, "7 5")
    p.text(638, 221, "Bắt đầu đổi lý do", 19, MUTED)
    for i in range(0, 21, 2):
        p.text(112+51*i, 567, i, 20, anchor="middle")
    for k, color in zip(("wPrice", "wDuration", "wHistory"), ("#925619", "#087783", "#774095")):
        pts = [(112+51*int(r["revision"]), 534-340*float(r[k])) for r in seq]
        for a, b in zip(pts, pts[1:]):
            p.line(*a, *b, color, 4)
        for x, y in pts:
            p.svg.append(f'<circle cx="{x}" cy="{y}" r="5" fill="{color}"/>')
    p.text(620, 604, "Tổng số phản hồi đã học", 20, MUTED, "middle")
    p.save("weights")


def counts(switch=False):
    if switch:
        p = Plot("thich-nghi", "V2 thích nghi sau khi đổi sở thích",
                 "30 tình huống mỗi hướng   ·   P = giá, D = thời gian, H = quen thuộc   ·   α = 0,10")
        source = "adaptation_summary"
        series = [r for r in rows(source) if r["alpha"] == DEFAULT]
        fields = ("already", "reachedLater", "missed")
        colors = ("#536a83", V2, RED)
        labels = ("Đúng từ đầu", "Đạt sau khi đổi", "Chưa đạt")
        total = 30
    else:
        p = Plot("so-cap", "Số tình huống V2 tốt hơn, bằng hoặc kém V1",
                 "So sánh RR@3 của từng cặp   ·   90 tình huống mỗi mốc   ·   α = 0,10")
        source = "metrics_by_feedback"
        series = rows(source)
        fields = ("better", "equal", "worse")
        colors = (V2, "#536a83", RED)
        labels = ("Tốt hơn", "Bằng nhau", "Kém hơn")
        total = 90
    p.text(48, 151, "Hướng đổi" if switch else "Số phản hồi", 20, MUTED)
    p.legend(list(zip(colors, labels)), 522, 225)
    for j in range(7):
        x = 195+j*131
        p.line(x, 183, x, 534)
        p.text(x, 565, j*total//6, 19, MUTED, "middle")
    p.text(1072, 191, "Số ca", 18, MUTED, "middle")
    gap = 330/len(series)
    for i, r in enumerate(series):
        y = 198+gap*(.5+i)
        name = CODES[r["old"]]+" → "+CODES[r["new"]] if switch else r["feedback"]
        p.text(106, y+7, name, 22, anchor="middle", bold=True)
        x = 195
        for j, (k, color) in enumerate(zip(fields, colors)):
            w = 786*int(r[k])/total
            if w:
                p.box(x, y-18, w, 36, color)
            p.text(1025+j*48, y+7, r[k], 21, color, "middle", True)
            x += w
    p.text(589, 603, "Số tình huống sau 10 phản hồi mới" if switch else "Số tình huống", 20, MUTED, "middle")
    p.save(source)


def latency():
    series = rows("performance_results")
    layers = [k for k in LAYERS if any(r["layer"] == k for r in series)]
    p = Plot("thoi-gian", "Thời gian trung bình theo kích thước catalog",
             "100 mẫu mỗi cột   ·   Đo cục bộ, tuần tự   ·   Mỗi tầng có thang thời gian riêng, bắt đầu từ 0")
    p.legend(MODELS)
    p.text(48, 151, "Thời gian trung bình (ms)", 20, MUTED)
    for i, layer in enumerate(layers):
        x0 = 90+375*i
        p.text(x0+155, 199, LAYERS[layer], 22, anchor="middle", bold=True)
        data = {(int(r["size"]), r["version"]): float(r["mean_ms"]) for r in series if r["layer"] == layer}
        dy = math.ceil(max(data.values())/4)
        for j in range(5):
            y = 535-j*76
            p.line(x0, y, x0+310, y, GRID if j else MUTED)
            p.text(x0-10, y+6, j*dy, 17, MUTED, "end")
        for j, n in enumerate(sorted({k[0] for k in data})):
            x = x0+31+62*j
            for k, (color, v) in enumerate(MODELS):
                h = 76*data[n, v]/dy
                p.box(x-22+23*k, 535-h, 20, h, color)
            p.text(x, 563, n, 18, anchor="middle")
    p.text(600, 606, "Số mục trong catalog", 20, MUTED, "middle")
    p.save("performance_results")


def make_html():
    def table(head, series):
        return ('<div class="scroll"><table><thead><tr>'+''.join('<th>'+escape(x)+'</th>' for x in head)
                +'</tr></thead><tbody>'+''.join('<tr>'+''.join('<td>'+escape(str(t))+'</td>' for t in r)
                                                 +'</tr>' for r in series)+'</tbody></table></div>')

    summary = json.loads((OUTPUT/"summary.json").read_bytes())
    main = rows("metrics_by_feedback")
    last = main[-1]
    compare = table(["Phản hồi", "HR@1 V1", "HR@1 V2", "HR@3 V1", "HR@3 V2", "MRR@3 V1", "MRR@3 V2",
                     "Δ HR@1 (đpt)"], [[r["feedback"], *(pct(r[k]) for k in ("v1_hr1","v2_hr1","v1_hr3","v2_hr3")),
                                        num(r["v1_mrr3"],4), num(r["v2_mrr3"],4), num(r["delta_hr1_pp"],2)] for r in main])
    profile = table(["Nhóm", "Phản hồi", "HR@1 V1", "HR@1 V2", "HR@3 V2", "MRR@3 V2", "NDCG@3 V2"],
                    [[NAMES[r["group"]], r["feedback"], pct(r["v1_hr1"]), pct(r["v2_hr1"]), pct(r["v2_hr3"]),
                      num(r["v2_mrr3"],4), num(r["v2_ndcg3"],4)] for r in rows("metrics_by_profile")])
    perf = table(["Tầng", "Mục", "Hợp lệ", "Bản", "TB", "P50", "P95", "P99", "Min", "Max", "SD"],
                 [[LAYERS[r["layer"]],r["size"],r["eligible"],r["version"],
                   *(num(r[k+"_ms"],2) for k in ("mean","p50","p95","p99","min","max","sd"))]
                  for r in rows("performance_results")])
    menu = "".join(f'<option value="{i}">{i+1:02} · {escape(p.title)}</option>' for i,p in enumerate(FIGURES))
    figures = "".join('<img alt="'+escape(p.title)+'" src="data:image/svg+xml;base64,' +
                      base64.b64encode(p.content.encode()).decode()+'">' for p in FIGURES)
    html = """<!doctype html>
<html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>PetCare · Thực nghiệm gợi ý dịch vụ</title>
<style>
*{box-sizing:border-box}body{margin:0 auto;max-width:1140px;padding:32px clamp(16px,4vw,52px);font:17px/1.5 Arial,sans-serif;color:#102d42}
header{border-top:5px solid #007561;padding-top:18px}strong{color:#007561}
h1{font-size:clamp(30px,4vw,46px);line-height:1.1;letter-spacing:-.03em;margin:16px 0}
p{max-width:85ch}h2{font-size:24px;margin:36px 0 12px}
table{width:100%;border-collapse:collapse;white-space:nowrap;font-size:15px;font-variant-numeric:tabular-nums}
.scroll{overflow:auto}th,td{padding:10px 12px;text-align:right;border-bottom:1px solid #dbe5e9}
th{color:#204659;background:#edf4f5}th:first-child,td:first-child{text-align:left}tr:hover{background:#eef8f4}
select,button{max-width:100%;min-height:44px;background:#fff;color:#102d42;border:1px solid #8299a2;border-radius:5px;padding:7px 12px;font:inherit}
button{cursor:pointer}button:hover{background:#e5f4f0}nav{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}
img{width:100%;min-width:740px}small{font-size:15px;color:#455f70}
@media print{img,img[hidden]{display:block;min-width:0;break-inside:avoid}nav{display:none}table{font-size:11px}th,td{padding:4px}.scroll{overflow:visible}}
</style>"""
    html += f"""<header><strong>PETCARE &nbsp; / &nbsp; THỰC NGHIỆM 3.0</strong>
<h1>Gợi ý dịch vụ theo sở thích</h1>
<p>Sau 10 phản hồi nhất quán, tỷ lệ đúng hạng nhất tăng từ <b>{pct(last["v1_hr1"])}</b> ở V1
lên <strong>{pct(last["v2_hr1"])}</strong> ở V2. Khoảng tin cậy 95% của mức tăng là
{num(last["hr1_lo_pp"],2)} đến {num(last["hr1_hi_pp"],2)} điểm phần trăm.</p>
<small>{summary["scenarios"]} tình huống mô phỏng · {summary["evaluations"]} lượt chính ·
{summary["violations"]}/{summary["returned"]} phương án vi phạm · α = 0,10</small></header>
<h2>So sánh theo số phản hồi</h2>{compare}
<p><small>Đpt là điểm phần trăm. Hai phiên bản cùng dùng V1 ở mốc 0. Chưa có dữ liệu chấp nhận của người dùng thật.</small></p>
<h2>Biểu đồ thực nghiệm</h2><nav><select aria-label="Chọn biểu đồ">{menu}</select>
<button id="prev">Trước</button><button id="next">Tiếp</button></nav><div class="scroll">{figures}</div>
<h2>Kết quả từng nhóm</h2>{profile}
<h2>Thời gian cục bộ (ms)</h2><p>100 lần đo sau 10 lượt làm nóng cho mỗi cấu hình. Tầng Java gồm HTTP tới Engine và PostgreSQL tạm.</p>{perf}
<p><small>Seed {summary["seed"]} · Dữ liệu tổng hợp, giới hạn trong các tình huống đã xây dựng.</small></p>"""
    html += """<script>
const s = document.querySelector('select'), imgs = [...document.images]
function show(i){s.selectedIndex=(i+imgs.length)%imgs.length;imgs.forEach((im,j)=>im.hidden=j!==s.selectedIndex)}
s.onchange=()=>show(s.selectedIndex)
document.querySelector('#prev').onclick=()=>show(s.selectedIndex-1)
document.querySelector('#next').onclick=()=>show(s.selectedIndex+1)
show(0)
</script></html>"""
    (OUTPUT/"index.html").write_bytes((html+"\n").encode())


def png():
    core = os.environ.get("PLAYWRIGHT_CORE")
    if not core:
        links = Path(os.environ.get("LOCALAPPDATA", "."))/"ms-playwright/.links"
        core = next((p.read_text().strip() for p in links.glob("*") if
                     p.is_file() and Path(p.read_text().strip()).name == "playwright-core"), "playwright-core")
    js = """
const {chromium}=require(process.env.PLAYWRIGHT_CORE),{pathToFileURL}=require('url');
(async()=>{
 const browser=await chromium.launch();
 try{
 const page=await browser.newPage({viewport:{width:1200,height:680},deviceScaleFactor:2});
 const errors=[];
 page.on('pageerror',e=>errors.push(e.message));
 await page.goto(pathToFileURL('index.html').href);
 for(const f of process.argv.slice(1)){
   const img=page.locator('img:visible');
   await img.evaluate(el=>el.decode());
   const url=await img.getAttribute('src');
   if(!url.startsWith('data:image/svg+xml'))throw Error(f);
   await page.locator('#next').click();
 }
 if(await page.locator('select').evaluate(el=>el.selectedIndex)!==0)throw Error('navigation');
 await page.setViewportSize({width:390,height:750});
 if(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth))throw Error('overflow');
 await page.setViewportSize({width:1200,height:680});
 for(const f of process.argv.slice(1)){
   await page.goto(pathToFileURL('charts/'+f+'.svg').href);
   await page.evaluate(()=>document.fonts.ready);
   const invalid=await page.evaluate(()=>Array.from(document.querySelectorAll('text')).filter(el=>{
     const b=el.getBBox();return b.x<0||b.y<0||b.x+b.width>1200||b.y+b.height>680}).map(el=>el.textContent));
   if(invalid.length)throw Error(invalid.join(','));
   await page.screenshot({path:'charts/'+f+'.png'});
 }
 if(errors.length)throw Error(errors.join(','));
 console.log(browser.version(),process.argv.length-1,'PNGs checked');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
"""
    subprocess.run(["node", "-e", js, *(p.name for p in FIGURES)], cwd=OUTPUT, check=True,
                   env=dict(os.environ, PLAYWRIGHT_CORE=core))


def pack(proof):
    names = ["README.md", "experiment_protocol.md", "preregistration.json", "evaluation_report.md",
             "index.html", "reproducibility.json", "performance_samples.csv", "performance_results.csv",
             "environment.json", *proof["first"]]
    names.extend(f"charts/{p.name}.{ext}" for p in FIGURES for ext in ("svg", "png"))
    destination = OUTPUT.with_name("adaptive-v2-results.zip")
    with ZipFile(destination, "w", ZIP_DEFLATED) as archive:
        for name in names:
            archive.write(OUTPUT/name, name)
        for path in (INPUT, INPUT.with_name("ema_java_2_4.csv")):
            archive.write(path, "data/"+path.name)
    with ZipFile(destination) as archive:
        assert archive.testzip() is None and len(archive.namelist()) == len(names)+2
        print(len(archive.namelist()), "files in", destination.name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--png", action="store_true")
    parser.add_argument("--zip", action="store_true")
    args = parser.parse_args()
    frozen()
    proof = json.loads((OUTPUT/"reproducibility.json").read_bytes())
    assert proof["first"] == proof["second"] == {k: sha((OUTPUT/k).read_bytes()) for k in proof["first"]}
    CHARTS.mkdir(exist_ok=True)
    comparison("hr1", "Tỷ lệ phương án đúng ở hạng nhất")
    comparison("hr3", "Tỷ lệ tìm thấy mục tiêu trong ba hạng đầu")
    comparison("mrr3", "Thứ hạng nghịch đảo trung bình trong Top 3")
    comparison("hr1", "Tỷ lệ đúng hạng nhất theo sở thích", True)
    matrix()
    weights()
    counts(True)
    matrix(True)
    latency()
    counts()
    make_html()
    if args.png:
        png()
    if args.zip:
        pack(proof)
