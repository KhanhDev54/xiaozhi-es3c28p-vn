# Khảo sát các dự án HUD / ESP32 dẫn đường trên GitHub

Ngày 23-12-2026. Quét 30 từ khoá tìm kiếm trên GitHub, được 457 repo; lọc còn khoảng 120 repo đúng chủ đề
(HUD xe, màn ESP32 chỉ đường, app cầu nối điện thoại), đọc kỹ README hoặc mã của khoảng 40 repo.
Số sao và ngày cập nhật lấy từ GitHub tại thời điểm quét. Phần "học được" là đánh giá của mình khi đọc
README/mã, chưa chạy thử từng dự án.

## 1. Bốn cách lấy dữ liệu dẫn đường

| Cách | Repo tiêu biểu | Ưu | Nhược |
|---|---|---|---|
| Đọc thông báo Android | [maisonsmd/esp32-google-maps](https://github.com/maisonsmd/esp32-google-maps) (94★, MIT), [skyforcetw/Garminuino](https://github.com/skyforcetw/Garminuino) (47★, MIT), [aiyu-ayaan/RideLink](https://github.com/aiyu-ayaan/RideLink), [jdmarshall95/atenboro-nav](https://github.com/jdmarshall95/atenboro-nav) | Không cần root, chạy với Google Maps | Không có giới hạn tốc độ, camera, làn; mỗi app viết chữ khác nhau |
| API riêng của app bản đồ | Waze Mod: [phucdt1234/Vietnav-companion-app](https://github.com/phucdt1234/Vietnav-companion-app) (MIT); OsmAnd AIDL: [thanhhaotv04/NavRide](https://github.com/thanhhaotv04/NavRide); 2GIS AIDL: atenboro-nav; Komoot BLE Connect: [jstiefel/esp32_komoot_ble](https://github.com/jstiefel/esp32_komoot_ble) | Dữ liệu đầy đủ, chính xác | Mỗi app một API; Waze Mod là bản mod |
| App bản đồ tự nói BLE với HUD | Sygic (menu ẩn "BLE HUD", iOS): [alexanderlavrushko/BLE-HUD-navigation-ESP32](https://github.com/alexanderlavrushko/BLE-HUD-navigation-ESP32) (184★), [pigro141/…LilygoTDisplayS3](https://github.com/pigro141/BLE-HUD-navigation-ESP32-LilygoTDisplayS3) (MIT); Waze tweak iPhone + Waze Mod: [hanguyenNEU/wazehud-esp32](https://github.com/hanguyenNEU/wazehud-esp32) (MIT, nền của repo này), [ShindouAris/WazeHUD](https://github.com/ShindouAris/WazeHUD), [quangdo92/waze-hud](https://github.com/quangdo92/waze-hud); Chronos: [fbiego/chronos-navio](https://github.com/fbiego/chronos-navio) (MIT) | Không cần app cầu nối | Phụ thuộc giao thức của từng app |
| Lấy từ xe (CarPlay / Android Auto / CAN) | [luka-dev/mib2q-carplay-rgi](https://github.com/luka-dev/mib2q-carplay-rgi) (763★), [helalaou/mzd-hudlink](https://github.com/helalaou/mzd-hudlink), [WARMW00D/HUD-VAG…](https://github.com/WARMW00D/HUD-VAG-MQB-MLB_Evo-CAN_bus-ESP32-S3-without-Touch-with_Navigation) (MIT), [sunlixWhyNotAvailable/byd-hud](https://github.com/sunlixWhyNotAvailable/byd-hud) | Dùng HUD zin của xe | Chỉ cho từng dòng xe; can thiệp đầu xe |

KenDev HUD dùng cả ba cách đầu: firmware nói HLP/1 (Waze tweak/Waze Mod kết nối thẳng), app HUD Bridge
đọc thông báo mọi app bản đồ và đọc API Waze Mod.

## 2. Học được gì và đã áp dụng

| Ý tưởng | Học từ | Trạng thái trong repo |
|---|---|---|
| Đọc giao diện thông báo (RemoteViews) khi phần chữ trống | maisonsmd/esp32-google-maps | ✅ có từ bản đầu |
| Đoán hướng rẽ từ hình mũi tên khi chữ không rõ | Garminuino (GoogleMap_Arrow_Recognize), meghundul/WaveTurn | ✅ bản đơn giản (`IconClassifier.kt`) |
| API dữ liệu Waze Mod: giới hạn tốc độ, camera, cảnh báo | Vietnav-companion-app | ✅ `WazeModClient.kt` |
| Gộp nguồn: chỉ đường từ app này, camera từ app kia | jdmarshall95/atenboro-nav (ưu tiên AIDL ~10 giây rồi mới dùng thông báo), sunlixWhyNotAvailable/byd-hud | ✅ `SourceMixer.kt` |
| Cơ sở dữ liệu camera và giới hạn tốc độ tra theo vị trí + hướng đi | WARMW00D/HUD-VAG (camera DB, lọc theo hướng), borconi/wirelessaamanipulator (camera GATSO mở) | ✅ lấy từ OpenStreetMap qua Overpass, tắt sẵn, bật trong app (`OsmRoads.kt`) |
| Gắn (host) widget "Cảnh báo" của VietMap Live rồi đọc ô giới hạn, tốc độ, 2 cảnh báo phía trước theo tên view thật | TomJerry Auto của Ken (`WidgetHud.java`, `BubbleWidget.java`; đã chạy thực tế) | ✅ `VietMapWidget.kt` + `VietMapWidgetParser.kt`; viết lại bằng Kotlin, chỉ dùng tên view. Biểu tượng cảnh báo chưa phân loại được (app ghi dấu vân tay biểu tượng vào nhật ký để học dần). **VietMap 3.4.4 đã bỏ widget** (theo [nguoimegame/ApkPatches](https://github.com/nguoimegame/ApkPatches)), nên cách này chỉ còn dùng cho bản cũ |
| Đọc chữ trên màn hình VietMap Live bằng Trợ năng (giới hạn tốc độ, camera, biển cấm) | [leolionart/AADisplay-DuoScreen](https://github.com/leolionart/AADisplay-DuoScreen) (`VietmapSource.kt`), [tuanha2002/Hudrelay2.0](https://github.com/tuanha2002/Hudrelay2.0) (`speed_limit_sign`) | ✅ `VietMapReaderService.kt` + `VietMapScreenParser.kt`; tên view là ước đoán, app ghi cây giao diện vào nhật ký để chỉnh. Không đọc được bong bóng: đó là cửa sổ không chạm được, Trợ năng không thấy |
| Đọc bong bóng nổi VietMap từ ảnh chụp màn hình | [minhhoang2608/cardroid](https://github.com/minhhoang2608/cardroid) (GPL-3.0, cần Shizuku) | ✅ `VietMapBubbleReader.kt`, `BubbleCapture.kt`: viết riêng, chụp qua Trợ năng nên không cần Shizuku hay root. Ảnh mẫu của cardroid chỉ dùng để đo bố cục và thử trên máy tính, không đưa vào repo |
| Hỏi lại Waze Mod khi xe đứng yên, bỏ bản tin cũ, tốc độ vàng khi gần giới hạn, nghỉ khi tắt xe | KhanhDev54/TomJerryAuto (GPL-3, chỉ học cách làm) | ✅ `WazeModClient.kt`, `HudService.kt`, `hud_near_limit` |
| Ngưỡng vượt tốc chỉnh được | WARMW00D (0–100 km/h), vuduyhung94/mzd-6-vietmap (+4 km/h) | ✅ mặc định 3 km/h |
| Tự bật khi bắt đầu dẫn đường, tự kết nối lại | Garminuino, RideLink | ✅ tự bật dịch vụ khi có thông báo dẫn đường; BLE tự tìm lại khi mất kết nối |
| Chế độ mô phỏng đi qua mọi kiểu rẽ | RideLink ("demo navigation through every turn type"), wazehud `fake_esp32.py --demo` | ✅ có cả trên app và công cụ PC |
| Trạng thái rõ ràng: chưa kết nối / không có tuyến / đang tính lại | pigro141, tunghuynh/ESP32S3-HUB-Sygic | ✅ firmware wazehud đã có; app gửi `nav=0` và câu "đang tính lại" |
| OTA qua Wi-Fi, file full/ota tách riêng, xoay màn 180° | wazehud, ShindouAris, quangdo92 | ✅ có trong firmware nền |
| Lật gương để chiếu lên kính lái | duyhpe/waze_hud_esp32s3, ShindouAris, WARMW00D (`HUD_LCD_MIRROR_X`) | ✅ Cài đặt › Lật gương, đổi luôn toạ độ cảm ứng |
| Thanh tiến độ tới chỗ rẽ, âm khi gặp camera | WARMW00D v31 | ✅ `turn_progress.c`, `alert_sound.c`, loa ES8311 của mạch |

## 3. Ý hay, chưa làm (đề xuất bước sau)

1. **Gửi nguyên hình mũi tên của Google Maps sang HUD** ([retweakeverything/esp32-oled-maps-hud](https://github.com/retweakeverything/esp32-oled-maps-hud), MIT).
   Hiện được mọi kiểu rẽ, kể cả vòng xuyến có số lối ra và làn đường, không cần đoán. Cần thêm kênh ảnh nhỏ
   trong firmware (firmware đã có kênh ảnh nền JPEG `8a7e0013`, có thể dùng làm mẫu).
2. **OsmAnd qua API AIDL chính thức** (NavRide dùng `getAppInfo().turnInfo`, có góc ra vòng xuyến). Đọc
   thông báo OsmAnd kém tin cậy (Garminuino đã bỏ hỗ trợ OsmAnd/Sygic vì chữ khó đọc). Cần kiểm giấy phép
   của file AIDL OsmAnd trước khi chép vào repo MIT.
3. **Giả lập giao thức BLE HUD của Sygic** trong firmware (alexanderlavrushko đã công bố định dạng: byte loại,
   giới hạn tốc độ, mã rẽ, chuỗi khoảng cách). Sygic iOS nối thẳng vào HUD, có giới hạn tốc độ. Chưa rõ Sygic
   Android có menu này không.
4. **Tương thích app Chronos** (fbiego/ChronosESP32; chronos-navio dùng thư viện này, MIT — giấy phép thư viện cần kiểm lại): người dùng chỉ cần cài Chronos, không cần HUD Bridge.
5. **Mũi tên động** (WARMW00D v31).
6. **Chụp màn hình VietMap / bản đồ rồi vẽ lại lên HUD** (MediaProjection): hiện đúng hình bong bóng hoặc một
   vùng bản đồ. Cần kênh ảnh trong firmware (như mục 1) và người dùng phải đồng ý chia sẻ màn hình mỗi lần.
   Bộ dữ liệu camera/biển báo VN đóng gói sẵn như [DangLamTung/navbridge](https://github.com/DangLamTung/navbridge)
   (8.600+ camera, 48.600+ biển) cũng là hướng hay, nhưng cần rõ nguồn và giấy phép dữ liệu.
7. **Làn đường cho Google Maps**: byd-hud lấy được làn nhờ bản Google Maps vá (ReVanced). Thông báo thường
   không có làn.

## 4. Đã cân nhắc và không làm

- **Giao thức HUD riêng của VietMap Live** ([dangkhoa116/mzd-vietnav-hud](https://github.com/dangkhoa116/mzd-vietnav-hud), AGPL-3.0):
  tác giả dịch ngược SDK HUD trong app. Theo ghi nhận của họ (22-10-2026), bản Android tìm HUD bằng Bluetooth
  Classic, mà ESP32-S3 chỉ có BLE nên không dùng được; bản iOS dùng BLE `FFF0` và đã nhận mạch giả lập. Không
  đưa vào vì: phụ thuộc dịch ngược ứng dụng thương mại (cần xem điều khoản của VietMap), mã nguồn tham khảo là
  AGPL, và nhánh Android không chạy được trên ES3C28P. VietMap Live trên Android vẫn được đọc qua thông báo.
- **Gofar**: không tìm thấy dự án mở nào. App có ô thêm tên gói, và tuỳ chọn nhận mọi app đánh dấu thông báo
  là dẫn đường.
- **Waze bản thường**: theo [ManDrake-hub/Navigator](https://github.com/ManDrake-hub/Navigator), thông báo của Waze
  trên Android gần như không có chữ chỉ đường. Muốn đủ dữ liệu cần Waze Mod.
- Các dự án can thiệp đầu xe (BMW, Mazda, Audi, BYD, Hyundai): không áp dụng cho HUD rời.

## 5. Danh sách repo đã đọc

ESP32 + điện thoại: alexanderlavrushko/BLE-HUD-navigation-ESP32, pigro141/BLE-HUD-navigation-ESP32-LilygoTDisplayS3,
maisonsmd/esp32-google-maps, appleshaman/CarPlayBLE (GPL-3.0), meghundul/WaveTurn (GPL-3.0), fbiego/chronos-navio,
retweakeverything/esp32-oled-maps-hud, nzzlinh/wenav_esp32, dongvanen/Google-maps-navigation-device,
hyutrn/Mini-Oled-Navigation, thanhhaotv04/NavRide, ManDrake-hub/Navigator, jstiefel/esp32_komoot_ble,
deanthecoder/SteedPilot, Pan-wh/esp32-car-dashboard, younes-makhchan/esp32-bike-nav-display, IamThejus/MotoNav,
jdmarshall95/atenboro-nav, tnvsai/YatraMate, rabbihossain/BikeNavESP32, macebio/bikegps, tunghuynh/ESP32S3-HUB-Sygic-JC4832W535,
copfee/car-hud-143c, nongxl/esp32_Navigation, NicolasDevel/roadpack (định tuyến ngoại tuyến trên vi điều khiển).

Waze HUD Việt Nam: hanguyenNEU/wazehud-esp32, duyhpe/waze_hud_esp32s3, ShindouAris/WazeHUD, quangdo92/waze-hud,
sontac/WazeHUD-CYD-2.8, kartoffelziel/waze-hud-cyd2.8, sdevice-vn/esp32s3-vietmap, daotronghieucm-afk/hud-firmware,
vthang87/esp32_vietmap_hud, phucdt1234/Vietnav-companion-app.

Android cầu nối / HUD xe: skyforcetw/Garminuino, aiyu-ayaan/RideLink, ghanshyam-pal/Ather-Nav, CitizenOneX/gmaps_nav_hud_frame,
sunlixWhyNotAvailable/byd-hud, borconi/wirelessaamanipulator, mapbox/mapbox-navigation-hud-demo,
WARMW00D/HUD-VAG-MQB-MLB_Evo-CAN_bus-ESP32-S3 (các bản), helalaou/mzd-hudlink, dangkhoa116/mzd-vietnav-hud,
vuduyhung94/mzd-6-vietmap, JustAnotherPU/waze-hud.

Lưu ý giấy phép: chỉ chép mã từ repo MIT (wazehud-esp32, và ý tưởng/giao thức từ maisonsmd, Vietnav). Các repo
GPL/AGPL chỉ đọc để học cách làm, không chép mã.
