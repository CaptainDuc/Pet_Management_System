"""Offline Expo Go smoke test. Only a dedicated disposable emulator and Testcontainers HTTP server."""
import datetime as dt
import http.client
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import threading
import time
import uuid
import xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = Path(__file__).resolve().parents[2]
EXPORT = ROOT / os.environ.get('PETCARE_EXPO_EXPORT', 'logs/catalog-4.3/export')
OUT = ROOT / 'logs/run44/android'
OUT.mkdir(parents=True, exist_ok=True)
ADB = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/platform-tools/adb.exe'
SERIAL = os.environ['PETCARE_EMULATOR']
assert SERIAL == 'emulator-5572'
API = os.environ.get('PETCARE_TEST_BACKEND')
assert not API or re.fullmatch('http://127.0.0.1:[0-9]+', API)
META = json.loads((EXPORT / 'metadata.json').read_text())['fileMetadata']['android']
APP = json.loads((ROOT / 'mobile/app.json').read_text())['expo']
APP.update(sdkVersion='58.0.0', hostUri='127.0.0.1:18430', platforms=['android'])
events = []
turns = []
feedback = []
offline = False


def adb(*args):
    # Do not include credentials in process errors or log the UI hierarchy.
    result = subprocess.run([str(ADB), '-s', SERIAL, *args], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode:
        raise RuntimeError('ADB failed: ' + args[0])
    return result.stdout


class Fixture(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def respond(self, status, body, content='application/json'):
        self.send_response(status)
        self.send_header('expo-protocol-version', '0')
        self.send_header('expo-sfv-version', '0')
        self.send_header('Content-Type', content)
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split('?')[0]
        if path == '/':
            manifest = dict(id=str(uuid.uuid4()), createdAt=dt.datetime.now(dt.timezone.utc).isoformat(),
                            runtimeVersion='exposdk:58.0.0',
                            launchAsset=dict(key=Path(META['bundle']).stem, contentType='application/javascript',
                                             url='http://127.0.0.1:18430/entry.bundle?platform=android'),
                            assets=[], metadata={}, extra=dict(expoClient=APP, scopeKey='@anonymous/petcare-mobile',
                            expoGo=dict(debuggerHost=APP['hostUri'],developer=dict(tool='expo-cli'),
                                        packagerOpts=dict(dev=False),mainModuleName='entry')))
            print('Expo Go manifest')
            return self.respond(200,json.dumps(manifest).encode())
        if path == '/entry.bundle':
            print('Android bundle')
            return self.respond(200,(EXPORT / META['bundle']).read_bytes(),'application/javascript')
        if path.startswith('/api/v1/'):
            return self.proxy()
        if path == '/status':
            return self.respond(200,b'packager-status:running','text/plain')
        for asset in META['assets']:
            key = Path(asset['path']).name
            if key in self.path:
                return self.respond(200,(EXPORT / asset['path']).read_bytes(),'application/octet-stream')
        if path != '/hot':
            print('asset not found',path[:100])
        self.respond(404,b'{}')

    def proxy(self):
        path = self.path.split('?')[0]
        if not API or offline:
            return self.respond(503,b'{}')
        if path.startswith('/api/v1/notifications/'):
            return self.respond(200,b'{"data":{"count":0}}')
        if not path.startswith('/api/v1/') or 'payment' in path or 'email' in path:
            return self.respond(403,b'{}')
        payload = self.rfile.read(int(self.headers.get('content-length',0)))
        headers = {k:v for k,v in self.headers.items() if k.lower() in ('authorization','content-type')}
        conn = http.client.HTTPConnection('127.0.0.1',int(API.split(':')[-1]),timeout=50)
        try:
            conn.request(self.command,self.path,body=payload,headers=headers)
            response = conn.getresponse()
            data = response.read()
            print(self.command,path.split('/')[-1],response.status)
            if path.endswith('/events'):
                events.append({**json.loads(payload), 'recommendationId':path.split('/')[-2]})
            if path.endswith('/feedback'):
                feedback.append(json.loads(payload))
            if path.endswith('/booking-chat') and response.status==200:
                turns.append(json.loads(data)['data'])
            self.respond(response.status,data)
        finally:
            conn.close()
    do_POST = proxy


def launch():
    adb('shell','am','start','-a','android.intent.action.VIEW','-d','exp://127.0.0.1:18430','host.exp.exponent')


def shot(name):
    (OUT / ('android-' + name + '.png')).write_bytes(adb('exec-out','screencap','-p'))


def tree():
    dump = adb('exec-out','uiautomator','dump','/dev/tty')
    if b'</hierarchy>' not in dump or b'<?xml' not in dump:
        return []
    nodes = ET.fromstring(dump[dump.index(b'<?xml'):].split(b'</hierarchy>')[0]+b'</hierarchy>').iter('node')
    visible = []
    for node in nodes:
        left,top,right,bottom = map(int,re.findall(r'-?\d+',node.get('bounds')))
        if bottom > top and right > left:
            visible.append(node)
    return visible


def find(label, attempts=6, scroll=False):
    for _ in range(attempts):
        nodes = tree()
        for node in nodes:
            if node.get('content-desc') == label:
                return node
        for node in nodes:
            if any(label in node.get(key,'') for key in ('text','content-desc')):
                return node
        if scroll:
            swipe()
        else:
            time.sleep(.6)
    raise AssertionError('Not visible: ' + label)


def swipe():
    adb('shell','input','swipe','390','1020','390','480','750')
    time.sleep(.5)


def tap(label, **opts):
    print('Tap', label)
    tap_node(find(label, **opts))


def tap_node(node):
    x,y,r,b = map(int,re.findall(r'\d+', node.get('bounds')))
    adb('shell','input','tap',str((x+r)//2),str((y+b)//2))
    time.sleep(.4)


def message(text):
    tap('Tin nhắn cho trợ lý PetCare')
    enter(text)
    hide_keyboard()
    tap('Gửi tin nhắn')
    time.sleep(1)


def hide_keyboard():
    if b'mInputShown=true' in adb('shell','dumpsys','input_method'):
        adb('shell','input','keyevent','4')
        time.sleep(.6)


def exercise():
    global offline
    tap('Email')
    enter(os.environ['CATALOG_CUSTOMER'])
    tap('Mật khẩu')
    enter(os.environ['CATALOG_PASS'])
    hide_keyboard()
    tap('Đăng nhập')
    if '--learn' in sys.argv:
        return learn()
    tap('Trợ lý PetCare',attempts=9)
    find('Tin nhắn cho trợ lý PetCare')
    assert turns and turns[-1]['revision']
    offline = True
    message('Goi y tam ve sinh, ve sinh tai va cat va mai mong, ngan sach 400000 dong, toi da 120 phut')
    find('Gửi lại yêu cầu')
    offline = False
    tap('Gửi lại yêu cầu')
    time.sleep(1.5)
    find('Gợi ý lại theo ưu tiên')
    if not events:
        swipe()
        time.sleep(1)
    shot('plan')
    assert turns[-1]['choices'][1]['label']=='Combo tắm, tai và móng'
    first = len(events)
    assert first == 1 and events[0]['optionId']==turns[-1]['choices'][0]['optionId']
    adb('shell','input','keyevent','3')
    time.sleep(2)
    assert len(events)==first
    adb('shell','input','keyevent','187')
    time.sleep(1)
    adb('shell','input','tap','360','760')
    time.sleep(1)
    find('Gợi ý lại theo ưu tiên')
    hide_keyboard()
    # Select the second option by its explicit offered rank in the comparison.
    tap('So sánh phương án',scroll=True)
    find('Hạng 1 và 2')
    shot('comparison')
    tap('Chọn phương án hạng 2', attempts=10,scroll=True)
    find('Giá phù hợp')
    assert not feedback
    assert len(events)==len(set(event['optionId'] for event in events))
    assert all(event['eventType']=='DISPLAYED' for event in events)
    assert turns[-1]['feedbackPrompt']['optionId']==turns[-2]['choices'][1]['optionId']
    tap('Thời gian thực hiện ngắn')
    tap('Giá phù hợp')
    shot('feedback')
    tap('Gửi phản hồi')
    find('Đã ghi nhận')
    assert set(feedback[0]['reasons'])=={'SHORT_DURATION','LOW_PRICE'}
    message('Ngay mai buoi sang')
    tap('Đến ',scroll=True)
    find('Xác nhận đặt lịch',scroll=True)
    shot('draft')
    tap('Xác nhận đặt lịch')
    find('Xem lịch vừa đặt')
    shot('confirmed')
    assert turns[-1]['booking']['totalAmount']==240000
    print('Native PASS')


def learn():
    tap('Đặt lịch cho bé')
    tap('Mimi')
    tap('Tìm dịch vụ đang hoạt động')
    enter('Fresh Care')
    hide_keyboard()
    swipe()
    tap('Combo tắm, tai và móng',scroll=True)
    find('1 mục')
    swipe()
    shot('catalog')
    tap('Trợ lý PetCare')
    find('Tin nhắn cho trợ lý PetCare')
    message('Goi y tam ve sinh, ve sinh tai va cat va mai mong, ngan sach 400000 dong, toi da 120 phut, sang mai')
    find('Gợi ý lại theo ưu tiên')
    choice = turns[-1]['choices'][0]
    assert choice['label']=='Combo tắm, tai và móng' and choice['modelVersion']=='adaptive-v2'
    assert choice['personalizationReason']
    # A personalized card is taller. Bring it into the viewport before checking DISPLAYED.
    if not any(n.get('text')==choice['label'] for n in tree()):
        adb('shell','input','swipe','390','1060','390','370','850')
        time.sleep(1)
        adb('shell','input','swipe','390','880','390','475','850')
    else:
        adb('shell','input','swipe','390','800','390','570','850')
    time.sleep(1)
    find(choice['label'])
    assert choice['availability']['staffCount'] == 0
    find('Chưa có giờ phù hợp')
    tap('Vì sao được gợi ý?', scroll=True)
    find('Đáp ứng 3/3 nhu cầu')
    shot('why')
    tap('Xem cách PetCare đánh giá', scroll=True)
    find('Mức ảnh hưởng', scroll=True)
    shot('score')
    tap('Đóng giải thích')
    select = find('Chọn phương án', scroll=True)
    shot('adaptive')
    # Before scrolling past the first card, no lower-ranked card should be tracked.
    displayed = [event['optionId'] for event in events]
    print('Visible ranks:',[c['rank'] for c in turns[-1]['choices'] if c['optionId'] in displayed])
    assert displayed==[choice['optionId']]
    assert all(event['eventType']=='DISPLAYED' and event['recommendationId']==choice['recommendationId']
               for event in events)
    tap_node(select)
    find('Giá phù hợp')
    assert turns[-1]['feedbackPrompt']['optionId']==choice['optionId']
    tap('Giá phù hợp')
    shot('low-price')
    tap('Gửi phản hồi')
    find('Đã ghi nhận')
    assert feedback==[{'optionId':choice['optionId'],'reasons':['LOW_PRICE']}]
    tap('Xem thay đổi sở thích', scroll=True)
    find('điểm phần trăm', scroll=True)
    shot('learning')
    print('Android LOW_PRICE PASS')


def enter(value):
    import shlex
    adb('shell','input','text',shlex.quote(value.replace(' ','%s')))


def start():
    # Verify both attributes before changing any running Expo Go session.
    expected = os.environ.get('PETCARE_TEST_AVD', 'PetCare43')
    home = os.environ.get('PETCARE_TEST_AVD_HOME')
    if not home or not re.fullmatch(r'[A-Za-z0-9_-]+', expected):
        raise RuntimeError('Configure a dedicated disposable test AVD and its directory')
    if (adb('emu','avd','name').splitlines()[0].decode() != expected or
            Path(adb('emu','avd','path').splitlines()[0].decode()).resolve() !=
            (Path(home) / (expected + '.avd')).resolve()):
        raise RuntimeError('Refusing to use a different emulator')
    adb('shell','input','keyevent','224')
    adb('shell','wm','dismiss-keyguard')
    adb('reverse','tcp:18430','tcp:18433')
    server = ThreadingHTTPServer(('127.0.0.1',18433),Fixture)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    adb('shell','am','force-stop','host.exp.exponent')
    # Dedicated disposable emulator only. Never touch a developer's Expo Go session.
    adb('shell','pm','clear','host.exp.exponent')
    time.sleep(1)
    launch()
    time.sleep(4)
    if b'host.exp.exponent' not in next((line for line in adb('shell','dumpsys','activity','activities').splitlines() if b'topResumedActivity' in line),b''):
        launch()
    return server


if __name__ == '__main__':
    fixture = start()
    try:
        time.sleep(3)
        # Expo Go can show its first-run sheet after the bundle has loaded on a cold AVD.
        for _ in range(15):
            nodes = tree()
            sheet = next((n for n in nodes if n.get('text') == 'Continue'), None)
            if sheet is not None:
                tap_node(sheet)
                adb('shell','input','keyevent','4')
                break
            if any(n.get('content-desc') == 'Email' for n in nodes):
                break
            time.sleep(.6)
        find('Email')
        print('Login screen ready')
        if API:
            exercise()
    finally:
        fixture.shutdown()
