# HUD Bridge: app bản đồ → HUD ô tô (ES3C28P)

App Android đọc dẫn đường từ các app bản đồ (Google Maps, Waze, Waze Mod, VietMap Live, OsmAnd,
Organic Maps, HERE WeGo, Sygic… và app bất kỳ có thông báo loại dẫn đường), lấy tốc độ từ GPS điện
thoại, rồi gửi sang HUD qua Bluetooth LE theo giao thức HLP/1 (`../docs/PROTOCOL.md`).

Cách dùng: xem README ở thư mục gốc của repo.

## Nguồn dữ liệu

- **Thông báo** (`service/NavListenerService.kt`): app trong `core/NavSources.kt`, app thêm tay, và
  (nếu bật) mọi app đánh dấu thông báo là `CATEGORY_NAVIGATION`. Chữ được đọc bởi
  `core/NavTextParser.kt` (tiếng Việt + tiếng Anh); không đọc được hướng thì đoán từ hình mũi tên.
- **Waze Mod** (`service/WazeModClient.kt`): API Binder của Waze Mod, có giới hạn tốc độ, camera, cảnh báo.
- **Gộp nguồn** (`core/SourceMixer.kt`): chỉ đường lấy từ nguồn đang dẫn đường cập nhật gần nhất (Waze Mod
  được ưu tiên); giới hạn tốc độ và cảnh báo bổ sung từ Waze Mod nếu nguồn chính không có.

## App gửi gì sang HUD

| Trường HLP/1 | Lấy từ |
|---|---|
| `nav` | Có nguồn nào đang dẫn đường hay không |
| `trn` | Câu chỉ dẫn ("Rẽ trái…"), nếu không đọc được thì đoán từ hình mũi tên |
| `dst` | Khoảng cách trong thông báo, trừ dần theo tốc độ GPS giữa hai lần cập nhật |
| `st` | Tên đường sau "vào / onto / lên / trên…" |
| `exit` | "lối ra thứ 2", "3rd exit" khi qua vòng xuyến |
| `eta`, `rmin`, `rm` | Dòng "15 phút · 7,8 km · 14:30" |
| `spd` | GPS điện thoại (không có GPS thì lấy từ Waze Mod) |
| `lim`, `over`, `alrs` | Waze Mod (nếu có) |

Chưa có: làn đường (`lan`); giới hạn tốc độ và camera khi không dùng Waze Mod.

## Đã kiểm tra / chưa kiểm tra

Đã kiểm tra trên máy build:
- 26 test JVM (bộ đọc chữ, dựng JSON, đoán mũi tên, gộp nguồn, Waze Mod) đều đạt.
- 404 dòng app tạo ra (tuyến mô phỏng và thông báo mẫu) được đưa qua **chính bộ
  giải mã C của firmware** (`hlp_core.c` + `hud_decode.c`, cắt 20 byte như BLE):
  decode 404/404, không tràn frame, không lỗi UTF-8, cờ vượt tốc đúng 128/128.

Chưa kiểm tra (cần điện thoại và board thật):
- Kết nối BLE thật giữa điện thoại và ES3C28P.
- Chữ thật trong thông báo của từng app bản đồ (Google Maps, VietMap, OsmAnd…), và API Waze Mod trên máy thật. Các cụm từ trong
  `NavTextParser.kt` là **ước đoán**. Nếu HUD hiện sai hướng, bấm *Sao chép nhật
  ký* trong app và gửi lại để bổ sung.
- Bộ đoán hình mũi tên mới chỉ thử trên hình vẽ giả.

## Build từ mã nguồn

Cần JDK 17+ và Android SDK 35.

```sh
./gradlew testDebugUnitTest assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Đối chiếu với bộ giải mã của firmware (tuỳ chọn):

```sh
./gradlew testDebugUnitTest -Dhlp.dump=/tmp/frames.hlp --rerun-tasks
cc -std=gnu17 -I $WAZE/firmware/main/hlp -I $WAZE/firmware/main/app -I $CJSON \
   $WAZE/test/host/decode_dump.c $WAZE/firmware/main/hlp/hlp_core.c \
   $WAZE/firmware/main/app/hud_decode.c $CJSON/cJSON.c -o decode_dump
./decode_dump /tmp/frames.hlp
```

## Cấu trúc

```
app/src/main/java/vn/hudbridge/
  core/HudState.kt          mã rẽ (khớp hud_turn_t), cảnh báo + dựng JSON HLP/1
  core/NavSources.kt        danh sách app bản đồ
  core/SourceMixer.kt       gộp nhiều nguồn
  core/WazeModMapper.kt     bản tin Waze Mod -> NavInfo
  core/NavTextParser.kt     đọc chữ thông báo Google Maps (VI/EN)
  core/IconClassifier.kt    đoán hướng từ hình mũi tên
  service/NavListenerService.kt   nhận thông báo app bản đồ
  service/WazeModClient.kt  kết nối API Waze Mod
  service/Prefs.kt          cài đặt
  service/HudService.kt     dịch vụ nền: GPS + gửi 2 lần/giây + ping 5 giây
  service/DemoRoute.kt      tuyến mô phỏng
  ble/HudBleClient.kt       quét, kết nối, ghi theo MTU, nhận dev/pong
  ui/MainActivity.kt        màn hình cấp quyền, bật/tắt, nhật ký
```

## Ghi nhận

- Giao thức HLP/1 và firmware: [hanguyenNEU/wazehud-esp32](https://github.com/hanguyenNEU/wazehud-esp32) (MIT).
- Cách đọc giao diện thông báo Google Maps khi phần chữ trống: theo ý tưởng của
  [maisonsmd/esp32-google-maps](https://github.com/maisonsmd/esp32-google-maps) (MIT).
- Dự án độc lập, không liên kết với Google hay Waze. Chỉ thao tác app khi xe đã dừng.
