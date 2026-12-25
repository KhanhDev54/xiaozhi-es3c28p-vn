#pragma once

/* Mũi tên dẫn đường vẽ bằng vector, phóng to thu nhỏ theo bố cục: rẽ, chếch,
 * ngoặt, quay đầu, vòng xuyến (các nhánh đi ngang qua tô mờ, số lối ra ở tâm),
 * ngã tách nhánh 13–16 và điểm đến. Đường cần đi sáng, đường không đi mờ. Mã
 * còn lại (phà) dùng glyph font. */

#include "board.h"
#include "lvgl.h"
#include <stdbool.h>

#define UI_MANEUVER_UNIT 64 /* ô thiết kế; mọi toạ độ trong ui_maneuver.c theo ô này */

lv_obj_t *ui_maneuver_create(lv_obj_t *parent);

/* Đổi cạnh ô vẽ (px), tối đa BOARD_MANEUVER_MAX. Hình cũ mất, phải vẽ lại. */
void ui_maneuver_set_size(lv_obj_t *canvas, int size);

/* Vẽ ngã rẽ `turn` (§4.1) với số lối ra `exit`. Trả false nếu ngã này không
 * thuộc loại vẽ bằng vector — khi đó canvas bị ẩn và bên gọi dùng glyph. */
bool ui_maneuver_draw(lv_obj_t *canvas, int turn, int exit, lv_color_t fg,
                      lv_color_t dim, lv_color_t bg);

/* Vẽ hình chỗ rẽ do app gửi (hud_state_t.picture), phóng to và làm mượt mép.
 * Trả false nếu không có hình hoặc thiếu bộ nhớ. */
bool ui_maneuver_draw_picture(lv_obj_t *canvas, const uint8_t *data, int id, lv_color_t fg,
                              lv_color_t bg);

/* Góc lối ra vòng xuyến theo quy ước LVGL (0° = phải, tăng theo chiều kim đồng
 * hồ, 90° = xuống). Tách ra để test host kiểm được mà không cần màn hình. */
int ui_maneuver_roundabout_exit_angle(int turn, int exit);
