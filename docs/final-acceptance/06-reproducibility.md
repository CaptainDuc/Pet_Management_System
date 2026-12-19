# 06 · Tái lập trên bản sao development

Gói nghiệm thu chứa bằng chứng và tài liệu. Cần cây mã đầy đủ trong [kiểm kê Git](07-git-readiness.md). Riêng commit `8c6651a` chưa có đầy đủ phần catalog và Expo. Dùng Windows 11, PowerShell, Docker Desktop Linux, Python 3.11.9, Java 21, Maven 3.9.9 và Node 24.14.1. Chạy từ gốc repo. Các lệnh có ghi dữ liệu bên dưới chỉ dành cho máy development tách biệt, chưa có cổng, container PetCare và volume đang dùng.

## 1 · Cài đặt

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
py -3.11 -m venv .venv
$py = (Resolve-Path .venv/Scripts/python.exe).Path
$env:PYTHONUTF8 = '1'
& $py -m pip install -r ai/recommendation/requirements.txt -r ai/agent/requirements.txt -r ai/rag/requirements.txt 'httpx==0.29.0' 'fastapi==0.165.1' 'pydantic==2.14.4' 'uvicorn==0.55.0'
npm.cmd --prefix web ci
npm.cmd --prefix mobile ci
npm.cmd install --prefix logs/run44/browser-tools --no-save playwright-core@1.66.0
$env:PLAYWRIGHT_CORE = (Resolve-Path logs/run44/browser-tools/node_modules/playwright-core).Path
node "$env:PLAYWRIGHT_CORE/cli.js" install chromium
```

Thay đường dẫn JDK nếu cần. Maven cần có trong PATH cho Payment. Wrapper của Backend, Gateway và Notification chạy từ thư mục chứa pom. Từ Bước 5.0, Git cho phép lưu JAR của Maven Wrapper. Nếu thiếu JAR, script sẽ tải khi chạy lần đầu. Expo SDK 58, gói expo 58.1.3, React Native 0.88.2. Xem [phiên bản thư viện](evidence/versions.txt). Các requirements dùng khoảng phiên bản. Khóa npm có trong hai dự án. Các lần đo ở đây dùng Maven ngoại tuyến với dependencies đã có.

## 2–6 · Cấu hình, Docker, migration, catalog và V2

Trên bản cài mới, sao chép `.env.example` thành `.env` chỉ khi đích chưa tồn tại. Tạo khóa JWT Base64 ngẫu nhiên đủ dài, khóa nội bộ và mật khẩu riêng cho DB, Redis, RabbitMQ. Để trống khóa nhà cung cấp, cổng thanh toán và mail thật. Không sao chép cấu hình cá nhân. `AI_RECOMMENDATION_V2_ENABLED` có trong Compose, có thể đặt từ PowerShell. Giữ tên DB và user development mặc định cho script seed.

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
# Hoàn thành cấu hình riêng trước khi khởi động
$env:AI_AGENT_ENABLED = 'false'
$env:AI_RECOMMENDATION_V2_ENABLED = 'true'
docker context show
docker compose config -q
docker compose up -d --build --wait
docker compose ps
docker compose exec backend-postgres psql -X -U petcare -d petcare -c 'SELECT version,success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1'
.\scripts\apply-catalog-dev.ps1
# Chỉ trên đích thử sạch đã đối chiếu bằng preview, V47 thành công
.\scripts\apply-catalog-dev.ps1 -Apply
```

Spring chạy Flyway khi khởi động. Trên V47 sạch, sau seed có 31 mục, 30 hoạt động, 45 liên kết. Máy đang dùng có thêm một mục cũ tắt. Khi cần thử tắt cờ trên máy riêng, đổi biến trước khi tạo lại riêng Backend. Kiểm thử tự động dùng spy, không đổi Compose. **Có thể bỏ qua toàn bộ phần Compose khi chỉ chạy hồi quy và demo tự động**. Cần Docker engine và các ảnh `pgvector/pgvector:pg16`, `postgres:16-alpine`, `rabbitmq:3.13-alpine` cùng ảnh Testcontainers tương thích.

## 7–9 · Website, Mobile và demo

Mở `http://localhost:3000/dashboard?tab=ai-chat` qua Compose. Muốn thử Expo Go thủ công trên AVD, đặt `EXPO_PUBLIC_API_URL` thành `http://10.0.2.2:8000/api/v1` trước khi chạy `npm.cmd --prefix mobile run android`. Dùng tài khoản giả có một pet mới theo [hướng dẫn bốn lượt](08-demo-guide.md). Không xác nhận booking trên DB dùng chung. Bản tự động dưới đây tự dựng người dùng, lịch và dữ liệu tạm. Agent mô hình ngoài bị vô hiệu hoặc được thay bằng fixture.

## 10 · Hồi quy tự động và demo trên Testcontainers

Không đặt biến live. Cần bốn tiến trình Maven theo module và hai lượt IT tách JVM để tránh dùng chung danh mục đã seed. Có thể thêm `-o` sau khi đã có cache. Kiểm tra mã thoát sau từng lệnh.

```powershell
$env:JWT_SECRET = (& $py -c "import secrets,base64; print(base64.b64encode(secrets.token_bytes(64)).decode())")
$opts = @('-B','-ntp','-Dapi.version=1.44','-Duser.timezone=Asia/Ho_Chi_Minh','-Dsurefire.exitTimeout=120')
mvn @opts -f services/api-gateway/pom.xml package
foreach ($module in 'payment-service','notification-service','backend') {
  Push-Location "services/$module"
  mvn @opts test
  Pop-Location
}
foreach ($module in 'recommendation','agent','rag') {
  Push-Location "ai/$module"
  & $py -B -m unittest discover -v -s tests
  Pop-Location
}
& $py -B -m unittest discover -v -s scripts/tests
Push-Location scripts
& $py -B -m unittest -v test_evaluate_ai_chat.py
Pop-Location
Push-Location web
node --test
node --test tests/recommendation.browser.mjs
npm.cmd run build
Pop-Location
node --test mobile/tests/recommendation.test.mjs
node scripts/check-remember-login.mjs
$env:EXPO_PUBLIC_API_URL = 'http://127.0.0.1:18430/api/v1'
$env:PETCARE_EXPO_EXPORT = 'logs/run44/export'
Push-Location mobile
node node_modules/expo/bin/cli export --platform all --no-bytecode --output-dir ../logs/run44/export --max-workers 2
Pop-Location
```

Để kiểm tra C02, dùng cây Mobile nguyên bản trước Bước 4, kèm các hàm dùng chung cùng commit. Cần lịch sử Git chứa `8c6651a` và một thư mục đích mới.

```powershell
New-Item -ItemType Directory logs/run44/old
git archive -o logs/run44/old.tar 8c6651a -- mobile web/src/components web/src/utils
tar -xf logs/run44/old.tar -C logs/run44/old
Push-Location logs/run44/old/mobile
npm.cmd ci --ignore-scripts --no-fund --no-audit
node node_modules/expo/bin/cli export --platform web --output-dir ../../legacy --max-workers 2
Pop-Location
$env:PETCARE_LEGACY_EXPORT = 'logs/run44/legacy'
```

Tạo AVD thử riêng tên `PetCare43` ở `$env:TEMP\petcare43-avd` bằng Android SDK, API 37 x86_64, 720 × 1600, mật độ 320, cài Expo Go SDK 58. Bài Android đặt lại dữ liệu Expo Go trên AVD này. Không dùng thiết bị cá nhân. Chạy trong cửa sổ riêng, chờ khởi động hoàn tất.

```powershell
$env:ANDROID_AVD_HOME = "$env:TEMP\petcare43-avd"
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd PetCare43 -no-window -no-audio -no-snapshot -gpu swiftshader -memory 2048 -port 5572
```

Quay về cửa sổ đã cấu hình Playwright và Expo. Nếu thiếu AVD, bỏ biến PETCARE_EMULATOR và báo hai ca skipped. Nếu thiếu gói cũ, bỏ PETCARE_LEGACY_EXPORT và báo C02 chưa xác minh.

```powershell
$env:PETCARE_EMULATOR = 'emulator-5572'
Push-Location services/backend
mvn @opts '-Dtest=CatalogExpansionIT' test
mvn @opts '-Dtest=CrossPlatformIT' test
Pop-Location
```

Đọc từng `TEST-*.xml` trong `target/surefire-reports` của module theo thời gian chạy. Các tệp `cross43.json`, `android-cross43.json`, `waves.json` và `catalog42.json` ở `services/backend/target`, ảnh trong `logs/run44`. Bộ số liệu trong thư mục evidence là bản đã lọc. Không gửi log thô hoặc XML chứa thông tin môi trường.

## 11 · Thực nghiệm

```powershell
& $py -B scripts/replay-acceptance.py logs/replay-new --java
& $py -B scripts/acceptance-catalog.py logs/catalog-new
```

Chọn hai thư mục đầu ra chưa tồn tại. Script đầu dùng `scripts/data/recommendation_scenarios.json`, `ema_java_2_4.csv`, protocol, preregistration, các script `recommendation_data.py`, `evaluate_recommendation.py`, `recommendation_benchmark.py`, `scripts/tests/WorkflowBenchmark.java` và `docs/adaptive-recommendation/analysis/tie_sensitivity.py`. Chạy không có `--java` để chỉ kiểm chất lượng. Bản có Java cần XML của DirectRecommendationIntegrationTest để dựng classpath. Script thứ hai cần XML RecommendationContractTest, catalog từ CatalogExpansionIT, `comparison-results.csv`, `catalog-proposal.csv` và `docs/service-catalog/experiment`. Không chạy trực tiếp bộ sinh gốc trong kho khi cần giữ nguyên mốc 3.0. Đối chiếu hash với [bảng so sánh](evidence/benchmark/comparison.csv). Các dòng `identical=True` dùng lại tệp từ [bộ gốc](../experiments/adaptive-v2/) hoặc [phân tích đồng hạng](../adaptive-recommendation/analysis/). Kết quả khác bản gốc nằm ở [benchmark 4.4](evidence/benchmark/).
