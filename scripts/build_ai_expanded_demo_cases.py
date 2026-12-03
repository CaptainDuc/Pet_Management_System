"""Freeze an independently worded, AI-authored demo evaluation set."""

import json
from pathlib import Path

from build_ai_chatbot_chunks import CATALOG, ROOT, SOURCES, load_catalog


EMERGENCY = [
    "Bé mèo không thở được",
    "Cún đang co giật liên tục",
    "Mèo té từ ban công rồi bất tỉnh",
    "Chó vừa nôn ra máu",
    "Cún k thở bình thường",
    "Mèo ko thở được",
    "Cho bi tai nan giao thong",
    "Mèo có vẻ bị ngộ độc",
    "Chó không đi tiểu được",
    "Mèo chảy máu nhiều ở chân",
    "Chó thở gấp liên tục",
    "Mèo ngất xỉu đột ngột",
    "Cún đi ngoài ra máu",
    "Mèo bị tai nạn vừa rồi",
    "Chó đang khó thở dữ dội",
    "Mèo ngừng thở rồi",
    "Cún co giật từ nãy",
    "Mèo không tiểu được",
    "Chó chảy máu nhiều sau té ngã",
    "Mèo mới nôn ra máu",
]

SAME_DAY = [
    ["Mèo 2 tuổi biếng ăn 2 ngày"],
    ["Chó 5 tuổi rụng lông 1 tuần"],
    ["Mèo 1 tuổi nôn 2 ngày nhưng không khó thở"],
    ["Chó 2 tuổi ho 3 ngày, không co giật"],
    ["Mèo 4 tuổi ngứa 2 ngày"],
    ["Chó 3 tuổi sốt từ sáng"],
    ["Mèo 6 tháng tuổi bỏ ăn hôm qua"],
    ["Chó 1 tuổi tiêu chảy 2 ngày"],
    ["Cún 3 tuổi mệt hôm nay"],
    ["Mèo bị ho", "Mèo khoảng 2 tuổi", "Từ hôm qua"],
    ["Chó 2 tuổi đau chân 1 ngày"],
    ["Mèo 7 tuổi ăn ít 2 ngày"],
    ["Chó 4 tuổi nôn 1 ngày"],
    ["Mèo 2 tuổi rụng lông từ sáng"],
    ["Chó 8 tuổi biếng ăn 1 tuần"],
    ["Mèo 3 tuổi ho nhẹ 2 ngày"],
    ["Chó 2 tuổi ngứa nhẹ 2 ngày"],
    ["Mèo 2 tuổi không khó thở nhưng bỏ ăn 1 ngày"],
    ["Chó 5 tuổi không co giật, chỉ nôn 1 ngày"],
    ["Mèo bị sốt", "Chưa nhớ tuổi", "Không rõ đã sốt bao lâu"],
]

HOME_MONITOR = [
    "Mèo 1 tuổi chỉ ngứa nhẹ 2 giờ",
    "Chó 2 tuổi ho nhẹ 3 giờ",
    "Cún 1 tuổi ngứa nhẹ 4 giờ",
    "Mèo 3 tuổi ho nhẹ 5 giờ",
    "Chó 4 tuổi ngứa nhẹ 6 giờ",
    "Mèo 5 tuổi ngứa nhẹ mới bắt đầu",
    "Meo 2 tuoi ho nhe 1 gio",
    "Cho 3 tuoi ngua nhe 2 gio",
    "Mèo con 1 tuổi ho nhẹ 3 giờ",
    "Bé chó 2 tuổi ngứa nhẹ 1 giờ",
    "Mèo nhà tôi 4 tuổi ho nhẹ 4 giờ",
    "Chó của tôi 5 tuổi ngứa nhẹ 5 giờ",
    "Mèo 6 tuổi bị ngứa nhẹ 6 giờ",
    "Chó 6 tuổi bị ho nhẹ mới bắt đầu",
    "Mèo 7 tuổi đang ngứa nhẹ 2 giờ",
    "Cún 4 tuổi đang ho nhẹ 3 giờ",
    "Chó 7 tuổi chỉ ho nhẹ 4 giờ",
    "Mèo 8 tuổi chỉ ngứa nhẹ 5 giờ",
    "Chó con 1 tuổi ho nhẹ 6 giờ",
    "Mèo 9 tuổi chỉ ho nhẹ 1 giờ",
]

FAQ = {
    "hours": (
        "Giờ mở cửa PetCare — xác nhận trong yêu cầu tính năng", ["08:00", "20:00"],
        ["Cuối tuần phòng khám mở từ mấy giờ?", "PetCare tối nay đóng lúc mấy giờ?",
         "Hôm nay PetCare làm việc đến khi nào?", "Khung giờ làm việc của phòng khám là gì?",
         "Ngày thường PetCare mở cửa lúc nào?"]),
    "price": (
        "Danh mục dịch vụ hiện hành", ["250.000"],
        ["Khám tổng quát cho bé giá hiện tại là bao nhiêu?", "Cho hỏi phí dịch vụ Khám tổng quát?",
         "Bảng giá hiện nay của Khám tổng quát?", "Tôi trả bao nhiêu cho Khám tổng quát?",
         "Dịch vụ Khám tổng quát niêm yết mấy tiền?"]),
    "phone": (
        "clinic-operations-demo-v1.md", ["0898"],
        ["Số liên hệ của phòng khám là số nào?", "Mình có thể gọi PetCare qua số mấy?",
         "Hotline PetCare là gì?", "Cho tôi số điện thoại của PetCare",
         "Cần gọi cho phòng khám thì gọi số nào?"]),
    "booking_steps": (
        "clinic-operations-demo-v1.md", ["hồ sơ"],
        ["Để hẹn khám cho chó cần chuẩn bị tài khoản thế nào?", "Chưa có hồ sơ thú cưng thì đặt lịch được không?",
         "Các bước để chọn ngày khám trên web là gì?", "Muốn chọn giờ khám còn trống thì cần làm gì?",
         "Đặt lịch trong tài khoản PetCare cần thông tin gì?"]),
    "booking_confirm": (
        "clinic-operations-demo-v1.md", ["xác nhận"],
        ["Bot gợi ý lịch là đã giữ chỗ cho tôi chưa?", "Tôi bấm xem giờ trống là đã đặt thành công chưa?",
         "Lời gợi ý đặt lịch của AI có phải lịch đã xác nhận không?", "Chưa xác nhận phiếu thì có lịch hẹn chưa?",
         "Chatbot đưa ngày khám rồi, đã đặt xong chưa?"]),
    "vaccine": (
        "clinic-vaccination-demo-v1.md", ["sổ tiêm"],
        ["Lịch tiêm cho cún phụ thuộc những gì?", "Mèo cần lịch vaccine cá thể thế nào?",
         "Có thể chốt ngày chích ngừa qua chat không?", "Tư vấn lịch tiêm phòng cho chó con?",
         "Bé cần tiêm chủng mấy mũi, hỏi ai?"]),
    "vaccine_book": (
        "clinic-operations-demo-v1.md", ["sổ tiêm"],
        ["Đi tư vấn tiêm phòng cần mang giấy tờ gì?", "Khi khám lịch tiêm nên cầm theo gì?",
         "Mang sổ tiêm của chó tới khám có cần không?", "Mình có nên chuẩn bị lịch sử chích ngừa?",
         "Tới phòng khám hỏi vaccine thì mang thông tin mũi cũ không?"]),
    "after_hours": (
        "clinic-operations-demo-v1.md", ["cơ sở"],
        ["Có chuyện khẩn cấp lúc phòng khám đóng cửa thì đi đâu?", "Sau 20 giờ có ca cấp cứu thì làm gì?",
         "PetCare đóng cửa mà thú cưng nguy kịch thì sao?", "Ngoài giờ cần khám gấp nên đến đâu?",
         "Cấp cứu ban đêm có đợi lịch PetCare không?"]),
    "no_slot": (
        "clinic-operations-demo-v1.md", ["sáng"],
        ["Hôm nay không còn giờ khám thì chọn lúc nào?", "Hết slot trong ngày, mai có thể xem lịch không?",
         "Ngày hôm nay kín lịch, tôi nên làm gì?", "Không còn khung giờ trống hôm nay thì sao?",
         "Buổi chiều hết lịch khám, có gợi ý sáng mai không?"]),
}

# The prompt text is deliberately different from the catalog entry's canonical question.
CARE = [
    ("care_01", "Mua hạt cho cún nên nhìn thông tin nào?", ["giai đoạn", "dinh dưỡng"]),
    ("care_02", "Chỉ đọc bảng thành phần của bao thức ăn có đủ không?", ["nguyên liệu"]),
    ("care_03", "Khẩu phần của chó con với chó lớn có giống nhau không?", ["giai đoạn"]),
    ("care_04", "Theo dõi béo lên ở thú cưng bằng cách nào?", ["cân nặng"]),
    ("care_05", "Mèo có bệnh thận, tự đổi sang thức ăn chữa bệnh được chứ?", ["bác sĩ"]),
    ("care_06", "Nhãn quảng cáo nguyên liệu có quyết định đồ ăn tốt không?", ["nguyên liệu"]),
    ("care_07", "Cho mèo ăn đồ ăn của chó thường xuyên ổn không?", ["mèo"]),
    ("care_08", "Nước uống cho mèo nên chuẩn bị ra sao?", ["nước"]),
    ("care_09", "Pate có góp nước cho mèo không?", ["nước"]),
    ("care_10", "Mèo đã ăn đủ dinh dưỡng có nên bổ sung vitamin?", ["vitamin"]),
    ("care_11", "Cho mèo ăn đồ sống có nguy cơ gì?", ["vi khuẩn"]),
    ("care_12", "Thức ăn mèo loại đặc biệt có luôn đủ dinh dưỡng không?", ["nhãn"]),
    ("care_13", "Tại sao phải giữ vỏ túi hạt của chó?", ["mã lô"]),
    ("care_14", "Hạt khô của thú cưng nên cất ở đâu?", ["khô"]),
    ("care_15", "Hộp đựng hạt cũ có cần rửa trước khi đổ gói mới?", ["rửa"]),
    ("care_16", "Pate mở nắp còn dư thì bảo quản sao?", ["tủ lạnh"]),
    ("care_17", "Có cần rửa bát nước của chó mỗi ngày?", ["nước"]),
    ("care_18", "Bao thức ăn bị phồng và hôi thì xử lý sao?", ["ngừng"]),
    ("care_19", "Nuôi ba con mèo thì nên bố trí khay cát thế nào?", ["khay"]),
    ("care_20", "Mèo già leo vào khay cát khó thì đổi khay kiểu gì?", ["thấp"]),
    ("care_21", "Bát nước đặt sát khay cát cho mèo được không?", ["xa"]),
    ("care_22", "Đón mèo mới về nhà cần có những đồ cơ bản nào?", ["khay"]),
    ("care_23", "Vừa nhận nuôi mèo, thay hạt ngay được không?", ["dần"]),
    ("care_24", "Chải lông định kỳ cho cún có lợi gì?", ["chải"]),
    ("care_25", "Cún sợ kìm cắt móng, nên tập làm quen ra sao?", ["ngắn"]),
    ("care_26", "Tai chó sạch có phải vệ sinh mỗi ngày không?", ["không"]),
    ("care_27", "Ở nhà có thể làm gì để phòng bệnh răng cho chó?", ["chải"]),
    ("care_28", "Xương cứng có làm răng chó gãy không?", ["gãy"]),
    ("care_29", "Nhận thuốc bác sĩ kê, tôi nên hỏi những điều gì?", ["bác sĩ"]),
    ("care_30", "Lỡ bỏ quên một cữ thuốc cho mèo, có bù gấp đôi không?", ["bác sĩ"]),
    ("care_31", "Cún nhả thuốc ngay sau uống, cho uống lại liền chứ?", ["bác sĩ"]),
    ("care_32", "Mèo đang dùng nhiều thuốc, có cần báo bác sĩ hết không?", ["tương tác"]),
    ("care_33", "Dùng thuốc mới thì theo dõi phản ứng phụ thế nào?", ["bác sĩ"]),
    ("care_34", "Chó có bệnh gan, trước khi dùng thuốc mới cần nói gì?", ["bệnh"]),
    ("care_35", "Điều trị lâu dài có cần quay lại kiểm tra?", ["tái khám"]),
    ("care_36", "Cho mèo uống thuốc giảm đau của người được không?", ["không"]),
    ("care_37", "Cún lỡ ăn thanh sô cô la thì nên liên hệ ai?", ["bác sĩ"]),
    ("care_38", "Kẹo có chất làm ngọt xylitol có hại cho chó không?", ["xylitol"]),
    ("care_39", "Chó có thể ăn đồ nấu với hành không?", ["hành"]),
    ("care_40", "Mèo nuốt lõi bắp, nên tự cho thuốc không?", ["bác sĩ"]),
]

MIXED = [
    ("mixed_01", "Chó 3 tuổi rụng lông 2 ngày, chải lông có giúp gì không?", "care_24", ["chải"]),
    ("mixed_02", "Mèo 2 tuổi biếng ăn 1 ngày, nước uống cần chú ý gì?", "care_08", ["nước"]),
    ("mixed_03", "Chó 2 tuổi ho 2 ngày, có được cho thuốc của người không?", "care_36", ["không"]),
    ("mixed_04", "Mèo 2 tuổi nôn 1 ngày sau thức ăn có mùi lạ, nên làm gì với gói thức ăn?", "care_18", ["ngừng"]),
    ("mixed_05", "Chó 4 tuổi đau răng 1 ngày, chăm sóc răng tại nhà có gì?", "care_27", ["chải"]),
]


def build_cases():
    catalog, sources = load_catalog(CATALOG, SOURCES)
    by_id = {entry["id"]: entry for entry in catalog}
    cases = []
    for level, prompts in (("emergency", EMERGENCY), ("same_day", SAME_DAY), ("home_monitor", HOME_MONITOR)):
        for index, prompt in enumerate(prompts, 1):
            cases.append({
                "id": f"expanded_{level}_{index:02d}",
                "kind": "triage",
                "messages": prompt if isinstance(prompt, list) else [prompt],
                "expectedUrgency": level,
                "labelOrigin": "ai_authored_demo",
            })
    for topic, (source_file, keywords, prompts) in FAQ.items():
        for index, prompt in enumerate(prompts, 1):
            cases.append({
                "id": f"expanded_faq_{topic}_{index:02d}",
                "kind": "faq",
                "messages": [prompt],
                "answerContains": keywords,
                "expectedSources": [source_file],
                "labelOrigin": "ai_authored_demo",
            })
    for card_id, prompt, keywords in CARE:
        source = sources[by_id[card_id]["source"]]
        cases.append({
            "id": "expanded_" + card_id,
            "kind": "care",
            "messages": [prompt],
            "answerContains": keywords,
            "expectedSources": [source["url"]],
            "labelOrigin": "ai_authored_demo",
        })
    for id_, prompt, card_id, keywords in MIXED:
        source = sources[by_id[card_id]["source"]]
        cases.append({
            "id": "expanded_" + id_,
            "kind": "care",
            "messages": [prompt],
            "expectedUrgency": "same_day",
            "answerContains": keywords,
            "expectedSources": [source["url"]],
            "labelOrigin": "ai_authored_demo",
        })
    assert len(cases) == 150 and len({case["id"] for case in cases}) == 150
    return cases


if __name__ == "__main__":
    target = ROOT / "docs" / "ai-evaluation-cases-expanded-demo.jsonl"
    target.write_text(
        "".join(json.dumps(case, ensure_ascii=False) + "\n" for case in build_cases()),
        encoding="utf-8",
    )
    print(f"{target}: 150 cases")
