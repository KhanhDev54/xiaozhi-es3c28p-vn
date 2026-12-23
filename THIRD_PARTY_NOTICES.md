# Third-party notices

Mã nguồn trong repo theo MIT (`LICENSE`). Firmware, simulator, test và công cụ lấy nền từ
[hanguyenNEU/wazehud-esp32](https://github.com/hanguyenNEU/wazehud-esp32) (MIT, `LICENSE-wazehud`).
App Android (`android/`) tham khảo cách làm của
[maisonsmd/esp32-google-maps](https://github.com/maisonsmd/esp32-google-maps) (MIT, đọc thông báo Google Maps) và
[phucdt1234/Vietnav-companion-app](https://github.com/phucdt1234/Vietnav-companion-app) (MIT, giao thức API dữ liệu Waze Mod).
Các thành phần dưới đây giữ license gốc.

| Thành phần | Vị trí | License |
|---|---|---|
| Barlow Condensed (font) | `firmware/main/ui/assets/font_{vn,dist,speed,limit,circle}_*.c` | SIL OFL 1.1 — `firmware/main/ui/assets/BarlowCondensed-OFL.txt` |
| Material Symbols (Google) | `firmware/main/ui/assets/font_icon_*.c` | Apache-2.0 |
| Biển báo đường bộ Việt Nam | `assets/signs/` | Public domain — nguồn từng file trong `assets/signs/manifest.json` |
| Ảnh nền pixel-art "Background 3" — Feony Labs | `firmware/main/ui/assets/bg_forest_city.c` | [Animated Pixel Art Backgrounds (Free)](https://feony-labs.itch.io/animated-pixel-art-backgrounds-free): dùng miễn phí, kể cả thương mại, được sửa đổi, không được bán lại. Đã thu nhỏ về 320×240 RGB565. **TODO: trang ghi đồng thời CC BY-ND 4.0 và CC0 — chờ tác giả xác nhận** |
| Logo khởi động | `firmware/main/ui/assets/logo_splash.c` | Tác giả dự án tự vẽ (từ `tweak/branding/icon.png`) |
| Thuật toán âm lịch | `firmware/main/system/lunar_calendar.c` | Chuyển từ npm `lunar` (MIT) |
| LVGL, ESP-IDF, esp_lvgl_port, esp_lcd_ili9341, cJSON, esp_jpeg | tải qua IDF Component Manager | MIT / Apache-2.0 theo từng component |

Nhãn hiệu và tuyên bố không liên kết: xem [DISCLAIMER.md](DISCLAIMER.md).

Cách gắn widget VietMap Live và tên các view trong widget học từ TomJerry Auto (KhanhDev54). Mã trong HUD Bridge được viết lại, không chép từ TomJerry Auto.
