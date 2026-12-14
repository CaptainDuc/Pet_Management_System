"""Tạo và kiểm tra dữ liệu mô phỏng cho PetCare trên Docker cục bộ."""
import argparse
import json
import os
from pathlib import Path
import secrets
import subprocess
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
CREDENTIALS = ROOT / "TAI_KHOAN_KIEM_THU_AI.local.txt"
# Tên, loài, cân nặng, nhãn cần tránh, dịch vụ từng dùng (gần nhất trước).
PROFILES = [
    ("Bắp", "DOG", 3.2, "", []),
    ("Mít", "CAT", 4.5, "", []),
    ("Nâu", "DOG", 8.5, "gà", ["Tắm vệ sinh"]),
    ("Bơ", "CAT", 3.8, "cá", ["Cắt móng"]),
    ("Bông", "DOG", 19.0, "bò", ["Cắt tỉa tạo kiểu", "Tắm vệ sinh"]),
    ("Mây", "CAT", 5.1, "gà, bò", ["Chải lông & gỡ rối", "Cắt móng"]),
    ("Sữa", "DOG", 12.7, "", ["Cắt móng", "Tắm vệ sinh", "Cắt tỉa tạo kiểu"]),
    ("Mun", "CAT", 6.2, "gà", ["Tắm vệ sinh", "Chải lông & gỡ rối", "Cắt móng"]),
]
EMAILS = [f"ai.demo.{i:02}@petcare.invalid" for i in range(1, len(PROFILES) + 1)]

# Chỉ chèn mới. Trùng email, thiếu vai trò hoặc danh mục không khớp sẽ hủy cả giao dịch.
SQL = """
BEGIN;
SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh';
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE TEMP TABLE samples (body jsonb) ON COMMIT DROP;
COPY samples FROM STDIN;
%s
\\.
DO $$
DECLARE
    sample jsonb;
    customer uuid;
    pet uuid;
    booking uuid;
    service services%%ROWTYPE;
    customer_role uuid;
    visit record;
    finished timestamptz;
    marker constant text := '[DEMO AI] Dữ liệu mô phỏng, không thu tiền';
BEGIN
    SELECT id INTO STRICT customer_role FROM roles WHERE name='CUSTOMER';
    FOR sample IN SELECT body FROM samples LOOP
        INSERT INTO users(email, password, full_name, role, status)
        VALUES (sample->>'email', crypt(sample->>'password', gen_salt('bf', 10)),
                'Khách mô phỏng ' || (sample->>'number'), 'CUSTOMER', 'ACTIVE') RETURNING id INTO customer;
        INSERT INTO user_roles(user_id, role_id) VALUES (customer, customer_role);
        INSERT INTO pets(owner_id, name, species, weight, allergies, notes)
        VALUES (customer, sample->>'name', sample->>'species', (sample->>'weight')::numeric,
                nullif(sample->>'avoid',''), marker) RETURNING id INTO pet;
        FOR visit IN SELECT * FROM jsonb_array_elements_text(sample->'history') WITH ORDINALITY LOOP
            SELECT * INTO STRICT service FROM services
                WHERE name=visit.value AND is_active AND NOT requires_veterinarian;
            finished := date_trunc('month', now()) - visit.ordinality * interval '14 days' + interval '10 hours';
            INSERT INTO bookings(customer_id, pet_id, status, total_amount, discount_amount, notes, created_at, updated_at)
            VALUES (customer, pet, 'COMPLETED', 0, service.base_price, marker,
                    finished - interval '1 day', finished) RETURNING id INTO booking;
            INSERT INTO booking_items(booking_id, service_id, status, unit_price, service_duration_minutes,
                                      created_at, started_at, completed_at, updated_at, care_result)
            VALUES (booking, service.id, 'COMPLETED', service.base_price, service.duration_minutes,
                    finished - interval '1 day', finished - service.duration_minutes * interval '1 minute',
                    finished, finished, '[DEMO AI] Đã hoàn tất ' || service.name || ' cho ' || (sample->>'name') || '.');
        END LOOP;
    END LOOP;
END $$;
%s;
"""


def seed(apply):
    endpoint = os.environ.get("DOCKER_HOST") or subprocess.check_output(
        ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"], text=True).strip()
    if not endpoint.startswith(("npipe:////./pipe/", "unix:///")):
        raise SystemExit("Chỉ hỗ trợ Docker cục bộ.")
    if CREDENTIALS.exists():
        raise SystemExit("Đã có tệp đăng nhập. Dùng --verify để kiểm tra lại, không ghi đè.")
    accounts = []
    for i, (email, profile) in enumerate(zip(EMAILS, PROFILES), 1):
        name, species, weight, avoid, history = profile
        accounts.append(dict(number=i, email=email, password=secrets.token_urlsafe(24),
                             name=name, species=species, weight=weight, avoid=avoid, history=history))
    rows = "\n".join(json.dumps(a, ensure_ascii=False) for a in accounts)
    # Tệp được tạo độc quyền trước khi ghi để luôn có thông tin đăng nhập nếu mất kết nối khi COMMIT.
    if apply:
        with CREDENTIALS.open("x", encoding="utf-8") as out:
            for a in accounts:
                out.write(f"Bé {a['name']} ({a['species']})\nEmail: {a['email']}\nMat khau: {a['password']}\n\n")
    command = ["docker", "compose", "exec", "-T", "backend-postgres", "sh", "-c",
               'exec psql -X -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"']
    result = subprocess.run(command, cwd=ROOT, input=(SQL % (rows, "COMMIT" if apply else "ROLLBACK")).encode(),
                            capture_output=True)
    if result.returncode:
        # Không in câu SQL hoặc nội dung COPY có mật khẩu.
        raise SystemExit("Không xác nhận được giao dịch. Kiểm tra Docker, pgcrypto, email trùng và danh mục. "
                         "Nếu đã ghi tệp, kiểm tra bằng --verify trước khi thử lại.")
    if apply:
        print("Đã tạo dữ liệu. Xem", CREDENTIALS)
    else:
        print("Chạy thử đạt, đã hoàn tác toàn bộ.")


def api(path, token=None, body=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = Request("http://127.0.0.1:8000/api/v1" + path, headers=headers,
                  data=json.dumps(body).encode() if body is not None else None)
    with urlopen(req, timeout=20) as response:
        payload = json.load(response)
        return payload.get("data")


def verify():
    blocks = CREDENTIALS.read_text("utf-8").strip().split("\n\n")
    for email, profile, block in zip(EMAILS, PROFILES, blocks, strict=True):
        name, species, weight, avoid, history = profile
        _, address, password = block.splitlines()
        if address != "Email: " + email:
            raise SystemExit("Sai thứ tự tài khoản mô phỏng.")
        session = api("/auth/login", body={"email": email, "password": password.removeprefix("Mat khau: ")})
        token = session["accessToken"]
        try:
            if session["user"]["roles"] != ["CUSTOMER"]:
                raise ValueError("Sai quyền tài khoản mô phỏng")
            pets = api("/pets", token)["content"]
            pet = next(p for p in pets if p["name"] == name)
            if (pet["species"], pet["weight"], pet.get("allergies") or "") != (species, weight, avoid):
                raise ValueError("Hồ sơ khác dữ liệu mẫu")
            visits = api(f"/pets/{pet['id']}/care-history", token)
            if [v["serviceName"] for v in visits] != history:
                raise ValueError("Lịch sử khác dữ liệu mẫu")
            reply = api("/ai/tips", token, {"petId": pet["id"], "question": "Xem ghi nhận lần chăm sóc gần nhất"})
            if reply["mode"] != "care_history" or reply["petId"] != pet["id"]:
                raise ValueError("Trợ lý chưa nhận diện đúng hồ sơ")
            if reply.get("serviceIds", []) != [v["serviceId"] for v in visits[:1]]:
                raise ValueError("Trợ lý chưa lấy đúng dịch vụ gần nhất")
            options = api("/ai/recommendations/options", token)
            service = next(o for o in options if o["name"] == (history or ["Tắm vệ sinh"])[0])
            plans = api("/ai/recommendations", token, {"petId": pet["id"], "serviceIds": [service["id"]]})
            single = next(o for o in plans["recommendations"] if o["serviceIds"] == [service["id"]])
            score = single["scores"]["history"]
            if score != (10 if history else 0):
                raise ValueError("Điểm lịch sử không khớp")
            products = api("/ai/recommendations/products", token, {"petId": pet["id"], "budget": 300000})
            if not products["recommendations"] or any(o["totalPrice"] > 300000 for o in products["recommendations"]):
                raise ValueError("Gợi ý sản phẩm không đáp ứng ngân sách")
            print(f"ĐẠT {name} · {len(visits)} lần chăm sóc · {score} điểm lịch sử · {len(products['recommendations'])} gợi ý sản phẩm")
        finally:
            api("/auth/logout", token, {"refreshToken": session["refreshToken"]})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--apply", action="store_true", help="Lưu tài khoản vào Docker cục bộ và kiểm tra")
    mode.add_argument("--verify", action="store_true", help="Kiểm tra lại các tài khoản đã tạo")
    args = parser.parse_args()
    if not args.verify:
        seed(args.apply)
    if args.apply or args.verify:
        verify()
