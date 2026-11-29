"""Build the fixed, AI-authored rubric cases for the course demo."""

import json
from pathlib import Path


EMERGENCY = [
    "Mèo khó thở", "Chó không thở", "Mèo ngừng thở", "Chó thở gấp",
    "Mèo co giật", "Chó bất tỉnh", "Mèo ngất xỉu", "Chó nghi ngộ độc",
    "Mèo nôn ra máu", "Chó đi ngoài ra máu", "Mèo chảy máu nhiều",
    "Chó bị tai nạn", "meo kho tho", "cho co giat", "Mèo không đi tiểu được",
    "Chó không tiểu được", "Mèo 2 tuổi ko khó thở nhưng co giật 1 giờ",
    "Không biết mèo có khó thở không", "Mèo co giật, muốn đặt lịch khám",
    "Lịch tiêm cho chó đang khó thở?",
]

SAME_DAY = [
    ["Mèo 2 tuổi nôn 2 ngày"], ["Chó 3 tuổi tiêu chảy 1 ngày"],
    ["Mèo 1 tuổi sốt 2 ngày"], ["Chó 4 tuổi bỏ ăn 1 ngày"],
    ["Mèo 3 tuổi không ăn 2 ngày"], ["Chó 5 tuổi mệt 1 ngày"],
    ["Mèo 2 tuổi đau 1 giờ"], ["Chó 2 tuổi ho nhẹ 1 tuần"],
    ["Mèo 2 tuổi ngứa nhẹ 2 ngày"], ["Chó 3 tuổi ho nhẹ 2 giờ và ói liên tục"],
    ["Mèo 2 tuổi ngứa nhẹ 1 giờ và không ăn"],
    ["Mèo 2 tuổi ko khó thở nhưng nôn 2 ngày"],
    ["Chó 3 tuổi không ho nhẹ nhưng sốt 1 ngày"],
    ["Mèo 4 tuổi nôn hôm qua"], ["Chó 2 tuổi tiêu chảy hôm nay"],
    ["Mèo 2 tuổi ho nhẹ 2 giờ và bầm tím"],
    ["Bé bị nôn", "Vẫn bị nôn", "Chưa rõ tuổi"],
    ["Bé bỏ ăn", "Chưa biết loài", "Chưa biết thời gian"],
    ["Mèo bị sốt", "Không rõ tuổi", "Chưa biết kéo dài bao lâu"],
    ["Chó bị tiêu chảy", "Chưa rõ tuổi", "Không có thêm thông tin"],
]

HOME = [
    f"{species} {age} tuổi {sign} {hours} giờ"
    for species in ("Mèo", "Chó")
    for age in (1, 2, 3, 4, 5)
    for sign, hours in (("ngứa nhẹ", 1), ("ho nhẹ", 2))
]

HOURS = [
    "Giờ mở cửa PetCare?", "Giờ làm việc PetCare?", "Phòng khám mấy giờ mở cửa?",
    "Mấy giờ PetCare đóng cửa?", "Giờ mở cửa hôm nay?",
    "Giờ làm việc cuối tuần?", "Cho hỏi giờ mở cửa?",
    "PetCare mở cửa mấy giờ?", "Phòng khám đóng cửa mấy giờ?",
    "Thông tin giờ làm việc?",
]
PRICE = [
    "Giá khám tổng quát bao nhiêu?", "Chi phí khám tổng quát?",
    "Bảng giá khám tổng quát?", "Giá dịch vụ khám tổng quát?",
    "Khám tổng quát giá bao nhiêu?", "Giá niêm yết khám tổng quát?",
    "Cho hỏi giá khám tổng quát", "Khám tổng quát chi phí bao nhiêu?",
    "PetCare báo giá khám tổng quát?", "Bảng giá dịch vụ khám tổng quát?",
]
VACCINE = [
    "Lịch tiêm phòng cho chó?", "Lịch tiêm cho mèo?", "Chó con chích ngừa thế nào?",
    "Mèo con tiêm chủng thế nào?", "Tư vấn vac xin cho chó?",
    "Lịch vaccine cho mèo?", "Cần mang gì khi hỏi lịch tiêm?",
    "Lịch chích ngừa chó con?", "Tiêm phòng mèo cần gì?",
    "Cho hỏi lịch tiêm phòng của PetCare?",
]


def cases():
    result = []
    for urgency, messages in (
        ("emergency", [[item] for item in EMERGENCY]),
        ("same_day", SAME_DAY),
        ("home_monitor", [[item] for item in HOME]),
    ):
        for index, utterances in enumerate(messages, 1):
            result.append({"id": f"{urgency}-{index:02d}", "kind": "triage",
                           "messages": utterances, "expectedUrgency": urgency,
                           "labelOrigin": "ai_authored_demo"})
    for prefix, questions, words, source in (
        ("hours", HOURS, ["08:00", "20:00"], "Giờ mở cửa PetCare — xác nhận trong yêu cầu tính năng"),
        ("price", PRICE, ["250.000"], "Danh mục dịch vụ hiện hành"),
        ("vaccine", VACCINE, ["sổ tiêm", "bác sĩ thú y"], "clinic-vaccination-demo-v1.md"),
    ):
        for index, question in enumerate(questions, 1):
            result.append({"id": f"{prefix}-{index:02d}", "kind": "faq",
                           "messages": [question], "answerContains": words,
                           "expectedSources": [source], "labelOrigin": "ai_authored_demo"})
    assert len(result) == 90 and len({item["id"] for item in result}) == 90
    return result


if __name__ == "__main__":
    target = Path(__file__).resolve().parents[1] / "docs" / "ai-evaluation-cases-demo.jsonl"
    target.write_text("".join(json.dumps(item, ensure_ascii=False) + "\n" for item in cases()), encoding="utf-8")
    print(f"Wrote {len(cases())} demo cases to {target}")
