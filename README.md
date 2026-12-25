# KenDev HUD · HUD dẫn đường cho ES3C28P 2.8"

Biến mạch **LCD Wiki ES3C28P** (ESP32-S3 N16R8, màn 2.8" 320×240, cảm ứng FT6336G) thành màn HUD
cho ô tô, xe máy, xe đạp: hướng rẽ, khoảng cách, tên đường, giờ đến, tốc độ, giới hạn tốc độ, camera và
cảnh báo theo biển báo Việt Nam. Có âm cảnh báo, xoay màn 180° và lật gương để chiếu lên kính lái.

Dữ liệu dẫn đường đến từ **mọi app bản đồ** trên điện thoại:

| App bản đồ | Cách lấy | Hướng rẽ | Giới hạn tốc độ / camera |
|---|---|---|---|
| Google Maps | đọc thông báo; chỗ rẽ lạ thì lấy nguyên hình (Android) | ✅ | ➖ (lấy thêm từ Waze Mod nếu đang chạy) |
| Waze Mod (Android) | API dữ liệu của Waze Mod | ✅ | ✅ |
| Waze tweak (iPhone) | HLP/1 qua BLE, có sẵn trong tweak | ✅ | ✅ |
| Waze bản thường | đọc thông báo (Android) | ⚠️ thông báo của Waze thường ít chữ chỉ đường | ➖ |
| VietMap Live | đọc thông báo + đọc bong bóng nổi từ ảnh chụp màn hình (Android 11+) | ⚠️ chưa thử trên máy thật | ⚠️ giới hạn tốc độ, 2 cảnh báo phía trước, cấm vượt (chưa thử trên máy thật) |
| OsmAnd / OsmAnd+, Organic Maps, HERE WeGo, Sygic, Magic Earth, Petal Maps | đọc thông báo (Android) | ⚠️ chưa thử trên máy thật | ➖ |
| App khác (Gofar…) | bật "nhận cả app dẫn đường khác" hoặc thêm tên gói app | ⚠️ tuỳ app | ➖ |

✅ có · ⚠️ có cách đọc nhưng cần thử với thông báo thật · ➖ chưa có

Với app không có giới hạn tốc độ / camera, có thể bật **lấy từ OpenStreetMap** trong app (tắt sẵn, vì vị trí
gần đúng được gửi tới máy chủ Overpass; dữ liệu `maxspeed` ở Việt Nam có thể thiếu).

Khảo sát các dự án HUD/ESP32 dẫn đường đã tham khảo: [docs/KHAO-SAT.md](docs/KHAO-SAT.md).

```
Google Maps / Waze / VietMap / OsmAnd / …  ──thông báo──┐
Waze Mod (Android)  ─────────API dữ liệu──────────────────┼─> app HUD Bridge ─┐
GPS điện thoại  ──────────────────────────────────────────┘                   ├─BLE HLP/1─> ES3C28P
Waze tweak (iPhone)  ─────────────────────────────────────────────────────────┘
```

## 1. Nạp firmware

1. Mở trang nạp <https://khanhdev54.github.io/xiaozhi-es3c28p-vn/> bằng Chrome/Edge trên máy tính.
2. Cắm mạch bằng cáp USB-C có truyền dữ liệu, bấm **Kết nối**, chọn cổng COM.
3. Chọn **KenDev HUD dẫn đường · ES3C28P 2.8"**, bật **Xoá toàn bộ flash** (lần đầu), bấm **Bắt đầu nạp**.

Hoặc nạp file `kendev-hud-es3c28p-full.bin` (mục Actions › artifact `firmware`) ở địa chỉ `0x0`.
Cập nhật về sau qua Wi-Fi: HUD phát Wi-Fi `KenDevHUD-OTA`, chọn file `kendev-hud-es3c28p-ota.bin`.

## 2. Cài app Android HUD Bridge

1. Tải `HudBridge.apk` trên trang nạp (mục 4) và cài lên điện thoại.
2. Mở app: **Cho phép đọc thông báo app bản đồ**, **Cho phép Bluetooth và vị trí**, rồi **Bắt đầu**.
3. Mở app bản đồ bất kỳ và bắt đầu dẫn đường.

Muốn thử khi chưa ra đường: bấm **Chạy thử tuyến giả lập**.
Nếu HUD hiện sai hướng với một app nào đó: bấm **Cài đặt › Sao chép nhật ký** trong app và gửi lại, nhật ký có
nguyên văn thông báo để bổ sung cách đọc.

Android 13 trở lên chặn quyền "đọc thông báo" và "Trợ năng" với app cài từ file APK: nếu nút bật bị mờ,
vào **Cài đặt › Ứng dụng › HUD Bridge › ⋮ › Cho phép cài đặt bị hạn chế**, rồi bật lại.

**Cài đặt của HUD** chỉnh được trên màn cảm ứng (Menu › Cài đặt) hoặc trong app (**Cài đặt › Màn hình HUD**, khi đang kết nối):

| Mục | Tác dụng |
|---|---|
| Bố cục | *Vòng tròn*: đủ thông tin · *Dải ngang*: số tốc độ to · *Xe máy*: mũi tên và số thật to, ít chi tiết |
| Màu tốc độ | Trắng, vàng khi còn cách giới hạn 5 km/h trở xuống, đỏ khi quá ngưỡng báo |
| Âm cảnh báo | Tắt / Nhỏ / Vừa / To. Camera kêu khi mới hiện và khi còn 200 m; vượt tốc kêu sau 1 giây, nhắc lại mỗi 10 giây; nguy hiểm, cảnh sát, tai nạn… kêu một lần. Xe đứng yên thì im |
| Lật gương (kính lái) | Chữ hiện ngược trên màn để đọc xuôi trên kính. Nếu ảnh trên kính bị ngược đầu thì đổi thêm **Xoay màn** |

**Loại xe:** chọn **Ô tô**, **Xe máy** hoặc **Xe đạp** trong app, đổi được cả khi đang chạy.

| | Ô tô | Xe máy | Xe đạp |
|---|---|---|---|
| Chỉ đường, tốc độ | có | có | có |
| Bố cục HUD tự chọn khi đổi loại xe | Vòng tròn | Xe máy | Xe máy |
| Giới hạn tốc độ từ bản đồ | có | có | ẩn |
| Camera, chốt | có | có | ẩn |
| Thu phí, lối ra cao tốc | có | ẩn | ẩn |
| Ngập, công trình, ổ gà… | có | có | có |

Giới hạn từ app bản đồ thường là giới hạn cho ô tô, app không tự đổi sang luật riêng của xe máy. Muốn chặt hơn thì
điền **Tốc độ tối đa của mình**: HUD dùng số nhỏ hơn giữa số này và biển báo.

Dùng VietMap Live để có giới hạn tốc độ / camera:

1. **Đọc bong bóng (VietMap 3.4.4 trở lên):** bản này đã bỏ hết widget màn hình chính, chỉ còn bong bóng nổi.
   Bật bong bóng dạng 2×2 trong VietMap, vào **Cài đặt › Đọc bong bóng VietMap** của HUD Bridge rồi bật
   **HUD Bridge: đọc VietMap Live** trong Trợ năng. Cần Android 11 trở lên và màn hình điện thoại phải sáng.
   App đọc được giới hạn tốc độ, hai cảnh báo phía trước (biển tốc độ, camera, camera đèn đỏ, cấm rẽ, thu phí,
   đường sắt, khu dân cư…) và biển cấm vượt đang có hiệu lực. Hình lạ hiện là "cảnh báo" kèm khoảng cách.
   Trong lúc gửi sang HUD, app chụp màn hình mỗi giây để tìm bong bóng. Ảnh có cả app đang mở, nhưng chỉ xử lý trong
   bộ nhớ máy, không lưu và không gửi đi.
2. **Đọc chữ trên màn hình VietMap:** khi VietMap mở toàn màn hình, cùng dịch vụ Trợ năng ở trên đọc chữ trong app.
3. **Gắn widget (VietMap cũ hơn 3.4.4):** nút **Gắn widget Cảnh báo** chỉ hiện khi bản VietMap trên máy còn widget.

Có thể vừa dẫn đường bằng Google Maps vừa để VietMap chạy nền để lấy cảnh báo.

Dùng Waze Mod: trong **Cài đặt**, bật **Dùng Waze Mod nếu có cài**, bấm **Cấp quyền Waze Mod** và đồng ý trong Waze. Cần bản V14 trở lên;
máy có nhiều bản (thường, Dual) thì app hỏi dùng bản nào. HUD hiện thêm làn đường, chỗ rẽ kế tiếp và mức kẹt xe. Khi vừa chạy
Google Maps vừa chạy Waze Mod, app lấy chỉ đường của app đang dẫn đường và lấy giới hạn tốc độ, camera
từ Waze Mod.

## 3. Cấu trúc repo

```
firmware/   Firmware ESP-IDF cho ES3C28P (LVGL, NimBLE, OTA, Wi-Fi) — nền wazehud-esp32
android/    App Android HUD Bridge (Kotlin, không thư viện ngoài)
web/        Trang nạp firmware qua trình duyệt (esptool-js) + tải APK
sim/        Simulator giao diện chạy trên máy tính (SDL2)
test/host/  Test giải mã HLP/1, cảnh báo, logic giao diện trên máy tính
tools/      Thiết bị BLE giả, codec HLP, chuyển ảnh/font
docs/       PROTOCOL.md (HLP/1), PORTING.md (thêm board)
```

## 4. Build

Firmware (ESP-IDF ≥ 5.5, đã kiểm với v6.1):

```bash
cd firmware
idf.py set-target esp32s3
idf.py build flash monitor
```

App Android (JDK 17, Android SDK 35):

```bash
cd android
./gradlew testDebugUnitTest assembleRelease
```

GitHub Actions (`.github/workflows/build.yml`) build cả hai, chạy test, và khi push lên `main` thì
đăng trang nạp + firmware + APK lên GitHub Pages.

## 5. Bản Xiaozhi cũ

Firmware trợ lý giọng nói Xiaozhi trước đây vẫn còn trong lịch sử git của nhánh `main`
(commit `8efc7c6`) và nhánh `legacy-ricky`.

## Ghi nhận và giấy phép

- Firmware, simulator, test, công cụ: nền từ [hanguyenNEU/wazehud-esp32](https://github.com/hanguyenNEU/wazehud-esp32) (MIT).
- Đọc thông báo Google Maps: tham khảo [maisonsmd/esp32-google-maps](https://github.com/maisonsmd/esp32-google-maps) (MIT).
- API dữ liệu Waze Mod: theo [phucdt1234/Vietnav-companion-app](https://github.com/phucdt1234/Vietnav-companion-app) (MIT).

Mã nguồn: [MIT](LICENSE). Font, ảnh, icon giữ license gốc: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Miễn trừ trách nhiệm: [DISCLAIMER.md](DISCLAIMER.md). Chỉ thao tác thiết bị và app khi xe đã dừng.
