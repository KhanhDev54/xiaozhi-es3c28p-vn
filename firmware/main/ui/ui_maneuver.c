#include "ui_maneuver.h"
#include "hud_state.h"

#include "esp_heap_caps.h"
#include <math.h>
#include <stdio.h>

LV_FONT_DECLARE(font_vn_16)
LV_FONT_DECLARE(font_vn_20)
LV_FONT_DECLARE(font_vn_26)

/* Hình học trong ô 64×64. Tâm vòng hơi lệch lên để nhánh vào phía dưới đủ dài
 * mà mắt vẫn nhận ra đó là "đường mình đang đi tới". */
#define CX 32
#define CY 31
#define STROKE 7
#define RING_R 18          /* bán kính NGOÀI — quy ước của lv_draw_arc */
#define RING_MID 15        /* tâm nét vòng = RING_R - STROKE/2 */
#define TIP_R 30           /* đỉnh mũi tên: 31-30 = 1 px cách mép trên */
#define HEAD_LEN 9
#define HEAD_HALF 8
#define ENTRY_ANGLE 90     /* nhánh vào luôn từ dưới lên */

/* Nhánh tách (giữ làn / lối ra): điểm tách và độ dài nhánh trước đầu mũi tên. */
#define FORK_Y 40
#define FORK_LEN 19

/* Nét của các ngã rẽ thường: đậm hơn vòng xuyến vì hình thoáng hơn. */
#define BOLD 9
#define BOLD_HEAD_LEN 17
#define BOLD_HEAD_HALF 14

/* Một canvas RGB565 duy nhất: chỉ ô ngã rẽ chính dùng tới. Buffer nằm
 * ở PSRAM, KHÔNG được khai báo static: RAM trong chỉ còn khối liền ~31 KB mà
 * BLE controller cần đúng 30 KB lúc khởi động — bản static 8 KB làm BLE_INIT
 * "Malloc failed" rồi reboot vòng (HUD nhấp nháy). */
static lv_draw_buf_t maneuver_buf;
static void *pixels;
static int size_px = UI_MANEUVER_UNIT;

/* Ô thiết kế 64 → px thật. */
static float px(float unit) { return unit * (float)size_px / UI_MANEUVER_UNIT; }
static int32_t px_round(float unit) { return (int32_t)lroundf(px(unit)); }
static lv_point_precise_t to_px(lv_point_precise_t p)
{
    return (lv_point_precise_t){px_round(p.x), px_round(p.y)};
}

int ui_maneuver_roundabout_exit_angle(int turn, int exit)
{
    /* VN đi bên phải nên vòng xuyến chạy NGƯỢC chiều kim đồng hồ: từ nhánh vào
       phía dưới, xe qua bên phải trước, rồi phía trên, rồi bên trái. */
    switch (turn) {
    case HUD_TURN_ROUNDABOUT_RIGHT:    return 0;
    case HUD_TURN_ROUNDABOUT_STRAIGHT: return 270;
    case HUD_TURN_ROUNDABOUT_LEFT:     return 180;
    case HUD_TURN_ROUNDABOUT:
        /* Waze không cho hướng, chỉ cho số lối ra: đoán theo thứ tự gặp lối ra
           trên vòng 4 nhánh. Con số vẫn in ở tâm nên đoán lệch không đánh lừa. */
        switch (exit) {
        case 1:  return 0;
        case 3:  return 180;
        /* Lối thứ 4 trên vòng 4 nhánh là quay đầu: nằm sát bên trái nhánh vào.
           135° chứ không phải 90° để mũi tên không đè lên nhánh vào. */
        case 4:  return 135;
        default: return 270;
        }
    default:
        return -1;
    }
}

static lv_point_precise_t polar_from(float ox, float oy, int angle_deg, float r)
{
    float a = (float)angle_deg * (float)M_PI / 180.0f;
    return (lv_point_precise_t){
        .x = (lv_value_precise_t)(ox + r * cosf(a)),
        .y = (lv_value_precise_t)(oy + r * sinf(a)),
    };
}

static lv_point_precise_t polar(int angle_deg, float r)
{
    return polar_from(CX, CY, angle_deg, r);
}

static void arc_at(lv_layer_t *layer, int cx, int cy, int radius, int width, int from, int to,
                   lv_color_t color)
{
    lv_draw_arc_dsc_t dsc;
    lv_draw_arc_dsc_init(&dsc);
    dsc.center.x = px_round(cx);
    dsc.center.y = px_round(cy);
    dsc.radius = px_round(radius);
    dsc.width = px_round(width);
    /* lv_draw_arc chạy theo chiều kim đồng hồ từ start tới end. */
    dsc.start_angle = from;
    dsc.end_angle = to;
    dsc.color = color;
    lv_draw_arc(layer, &dsc);
}

static void arc(lv_layer_t *layer, int from, int to, lv_color_t color)
{
    arc_at(layer, CX, CY, RING_R, STROKE, from, to, color);
}

static void line_w(lv_layer_t *layer, lv_point_precise_t a, lv_point_precise_t b, int width,
                   lv_color_t color)
{
    lv_draw_line_dsc_t dsc;
    lv_draw_line_dsc_init(&dsc);
    dsc.p1 = to_px(a);
    dsc.p2 = to_px(b);
    dsc.width = px_round(width);
    dsc.color = color;
    dsc.round_start = 1;
    dsc.round_end = 1;
    lv_draw_line(layer, &dsc);
}

static void line(lv_layer_t *layer, lv_point_precise_t a, lv_point_precise_t b, lv_color_t color)
{
    line_w(layer, a, b, STROKE, color);
}

/* Đầu mũi tên có đỉnh ở `tip`, hướng theo `angle_deg` (quy ước LVGL). Tính
   thẳng ra px để không bị răng cưa do làm tròn ở ô 64. */
static void head(lv_layer_t *layer, lv_point_precise_t tip, int angle_deg, float length,
                 float half, lv_color_t color)
{
    float a = (float)angle_deg * (float)M_PI / 180.0f;
    float tx = px(tip.x), ty = px(tip.y);
    float bx = tx - cosf(a) * px(length), by = ty - sinf(a) * px(length);
    float hx = -sinf(a) * px(half), hy = cosf(a) * px(half);
    lv_draw_triangle_dsc_t dsc;
    lv_draw_triangle_dsc_init(&dsc);
    dsc.p[0] = (lv_point_precise_t){lroundf(tx), lroundf(ty)};
    dsc.p[1] = (lv_point_precise_t){lroundf(bx + hx), lroundf(by + hy)};
    dsc.p[2] = (lv_point_precise_t){lroundf(bx - hx), lroundf(by - hy)};
    dsc.color = color;
    lv_draw_triangle(layer, &dsc);
}

static void arrow_head(lv_layer_t *layer, lv_point_precise_t tip, int angle_deg, lv_color_t color)
{
    head(layer, tip, angle_deg, HEAD_LEN, HEAD_HALF, color);
}

static void draw_roundabout(lv_layer_t *layer, int exit_angle, int exit, lv_color_t fg,
                            lv_color_t dim)
{
    /* Phần vòng KHÔNG đi qua tô mờ: chiều kim đồng hồ từ nhánh vào tới lối ra. */
    arc(layer, ENTRY_ANGLE, exit_angle, dim);
    /* Quãng đi thật (ngược chiều kim đồng hồ từ dưới tới lối ra) bằng đúng cung
       theo chiều kim đồng hồ từ lối ra về nhánh vào. */
    arc(layer, exit_angle, ENTRY_ANGLE, fg);

    /* Nhánh vào. */
    line(layer, (lv_point_precise_t){CX, UI_MANEUVER_UNIT - 3},
         (lv_point_precise_t){CX, CY + RING_MID}, fg);

    /* Nhánh ra + đầu mũi tên. */
    line(layer, polar(exit_angle, RING_MID), polar(exit_angle, TIP_R - HEAD_LEN + 1), fg);
    arrow_head(layer, polar(exit_angle, TIP_R), exit_angle, fg);

    if (exit > 0 && exit < 10) {
        char text[4];
        snprintf(text, sizeof(text), "%d", exit);
        lv_draw_label_dsc_t label;
        lv_draw_label_dsc_init(&label);
        label.text = text;
        label.text_local = 1;
        const lv_font_t *font = size_px >= 110 ? &font_vn_26 : size_px >= 80 ? &font_vn_20
                                                                             : &font_vn_16;
        label.font = font;
        label.color = fg;
        label.align = LV_TEXT_ALIGN_CENTER;
        int h = font->line_height, cx = px_round(CX), cy = px_round(CY), half = px_round(10);
        lv_area_t area = {cx - half, cy - h / 2, cx + half, cy - h / 2 + h};
        lv_draw_label(layer, &label, &area);
    }
}

/* Ngã tách: đường chính đi thẳng tô mờ, nhánh cần vào tách 45° sang `side`
   (-1 trái, +1 phải). Waze iOS chỉ có MỘT ảnh cho cả lối ra, giữ làn lẫn rẽ
   chếch ở chỗ tách nhánh (xem tweak hlpTurnFromImageName), nên một hình chung
   cho 13–16 trung thực hơn là giả vờ phân biệt được. */
static void draw_fork(lv_layer_t *layer, int side, lv_color_t fg, lv_color_t dim)
{
    lv_point_precise_t split = {CX, FORK_Y};
    line(layer, split, (lv_point_precise_t){CX, 4}, dim);
    line(layer, (lv_point_precise_t){CX, UI_MANEUVER_UNIT - 3}, split, fg);
    int angle = side > 0 ? 315 : 225;
    line(layer, split, polar_from(split.x, split.y, angle, FORK_LEN), fg);
    arrow_head(layer, polar_from(split.x, split.y, angle, FORK_LEN + HEAD_LEN - 1), angle, fg);
}

static int fork_side(int turn)
{
    switch (turn) {
    case HUD_TURN_KEEP_LEFT:
    case HUD_TURN_EXIT_LEFT:  return -1;
    case HUD_TURN_KEEP_RIGHT:
    case HUD_TURN_EXIT_RIGHT: return 1;
    default:                  return 0;
    }
}

typedef struct { int x, y; } unit_t;

/* Lật trái-phải: hình bên dưới đều dựng cho phía TRÁI (side = -1). */
static lv_point_precise_t at(int side, int x, int y)
{
    return (lv_point_precise_t){side < 0 ? x : UI_MANEUVER_UNIT - x, y};
}
static int turn_angle(int side, int angle) { return side < 0 ? angle : (540 - angle) % 360; }

static void corner(lv_layer_t *layer, int side, unit_t center, int radius, int from, int to,
                   lv_color_t fg)
{
    int x = side < 0 ? center.x : UI_MANEUVER_UNIT - center.x;
    int a = side < 0 ? from : turn_angle(side, to), b = side < 0 ? to : turn_angle(side, from);
    /* Bán kính tính tới giữa nét; lv_draw_arc cần bán kính ngoài. */
    arc_at(layer, x, center.y, radius + BOLD / 2, BOLD, a, b, fg);
}

/* Trả false nếu mã không thuộc nhóm này. */
static bool draw_turn(lv_layer_t *layer, int turn, lv_color_t fg, lv_color_t bg)
{
#define LINE(ax, ay, bx, by) line_w(layer, at(side, ax, ay), at(side, bx, by), BOLD, fg)
#define HEAD(x, y, angle) \
    head(layer, at(side, x, y), turn_angle(side, angle), BOLD_HEAD_LEN, BOLD_HEAD_HALF, fg)
    int side = -1;
    switch (turn) {
    case HUD_TURN_CONTINUE:
        LINE(32, 59, 32, 20);
        HEAD(32, 3, 270);
        return true;
    case HUD_TURN_RIGHT: side = 1; /* fall through */
    case HUD_TURN_LEFT:
        LINE(45, 59, 45, 34);
        corner(layer, side, (unit_t){33, 34}, 12, 270, 360, fg);
        LINE(33, 22, 22, 22);
        HEAD(5, 22, 180);
        return true;
    case HUD_TURN_SLIGHT_RIGHT: side = 1; /* fall through */
    case HUD_TURN_SLIGHT_LEFT:
        LINE(40, 59, 40, 38);
        LINE(40, 38, 24, 22);
        HEAD(12, 10, 225);
        return true;
    case HUD_TURN_SHARP_RIGHT: side = 1; /* fall through */
    case HUD_TURN_SHARP_LEFT:
        LINE(46, 59, 46, 12);
        LINE(46, 12, 23, 35);
        HEAD(11, 47, 135);
        return true;
    case HUD_TURN_U_TURN_RIGHT: side = 1; /* fall through */
    case HUD_TURN_U_TURN:
        LINE(48, 59, 48, 22);
        corner(layer, side, (unit_t){33, 22}, 15, 180, 360, fg);
        LINE(18, 22, 18, 34);
        HEAD(18, 51, 90);
        return true;
    case HUD_TURN_ARRIVE:
        head(layer, at(side, 32, 60), 90, 32, 17, fg);
        arc_at(layer, 32, 23, 19, 19, 0, 360, fg);
        arc_at(layer, 32, 23, 7, 7, 0, 360, bg);
        return true;
    default:
        return false;
    }
#undef LINE
#undef HEAD
}

static bool drawable(int turn)
{
    switch (turn) {
    case HUD_TURN_CONTINUE:
    case HUD_TURN_LEFT:
    case HUD_TURN_RIGHT:
    case HUD_TURN_SLIGHT_LEFT:
    case HUD_TURN_SLIGHT_RIGHT:
    case HUD_TURN_SHARP_LEFT:
    case HUD_TURN_SHARP_RIGHT:
    case HUD_TURN_U_TURN:
    case HUD_TURN_U_TURN_RIGHT:
    case HUD_TURN_ARRIVE:
        return true;
    default:
        return fork_side(turn) != 0 || ui_maneuver_roundabout_exit_angle(turn, 0) >= 0;
    }
}

lv_obj_t *ui_maneuver_create(lv_obj_t *parent)
{
    lv_obj_t *canvas = lv_canvas_create(parent);
    lv_obj_add_flag(canvas, LV_OBJ_FLAG_HIDDEN);
    /* Cấp một lần cho cỡ lớn nhất. Ưu tiên PSRAM, board không PSRAM (CYD) lấy
       SRAM trong. Thiếu cả hai thì chỉ mất hình vector: ui_maneuver_draw trả
       false và bên gọi quay về glyph font. */
    uint32_t bytes = lv_draw_buf_width_to_stride(BOARD_MANEUVER_MAX, LV_COLOR_FORMAT_RGB565)
                     * BOARD_MANEUVER_MAX;
    pixels = heap_caps_malloc_prefer(bytes, 2, MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT,
                                     MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
    ui_maneuver_set_size(canvas, UI_MANEUVER_UNIT);
    return canvas;
}

void ui_maneuver_set_size(lv_obj_t *canvas, int size)
{
    size_px = size > BOARD_MANEUVER_MAX ? BOARD_MANEUVER_MAX : size;
    if (!pixels) return;
    uint32_t stride = lv_draw_buf_width_to_stride(size_px, LV_COLOR_FORMAT_RGB565);
    lv_draw_buf_init(&maneuver_buf, size_px, size_px, LV_COLOR_FORMAT_RGB565, stride, pixels,
                     stride * size_px);
    lv_canvas_set_draw_buf(canvas, &maneuver_buf);
    lv_obj_add_flag(canvas, LV_OBJ_FLAG_HIDDEN);
}

bool ui_maneuver_draw(lv_obj_t *canvas, int turn, int exit, lv_color_t fg,
                      lv_color_t dim, lv_color_t bg)
{
    int angle = ui_maneuver_roundabout_exit_angle(turn, exit);
    int side = fork_side(turn);
    if (!drawable(turn) || !maneuver_buf.data) {
        lv_obj_add_flag(canvas, LV_OBJ_FLAG_HIDDEN);
        return false;
    }

    lv_canvas_fill_bg(canvas, bg, LV_OPA_COVER);
    lv_layer_t layer;
    lv_canvas_init_layer(canvas, &layer);
    if (angle >= 0) draw_roundabout(&layer, angle, exit, fg, dim);
    else if (side) draw_fork(&layer, side, fg, dim);
    else draw_turn(&layer, turn, fg, bg);
    lv_canvas_finish_layer(canvas, &layer);
    lv_obj_remove_flag(canvas, LV_OBJ_FLAG_HIDDEN);
    return true;
}

static float picture_bit(const uint8_t *bits, int x, int y)
{
    if (x < 0 || y < 0 || x >= HUD_PIC_SIZE || y >= HUD_PIC_SIZE) return 0;
    int i = y * HUD_PIC_SIZE + x;
    return (float)(bits[i / 8] >> (7 - i % 8) & 1);
}

/* B-spline bậc hai: trộn 3 điểm quanh `u`, cạnh chéo của hình 1 bit hết bậc thang. */
static void spline(float u, int *nearest, float w[3])
{
    *nearest = (int)floorf(u + 0.5f);
    float t = u - (float)*nearest;
    w[0] = 0.5f * (0.5f - t) * (0.5f - t);
    w[1] = 0.75f - t * t;
    w[2] = 0.5f * (0.5f + t) * (0.5f + t);
}

bool ui_maneuver_draw_picture(lv_obj_t *canvas, const uint8_t *bits, lv_color_t fg,
                              lv_color_t bg)
{
    if (!bits || !maneuver_buf.data) return false;
    float scale = (float)HUD_PIC_SIZE / size_px;
    for (int y = 0; y < size_px; ++y) {
        uint16_t *row = (uint16_t *)(maneuver_buf.data + y * maneuver_buf.header.stride);
        int j;
        float wy[3];
        spline(((float)y + 0.5f) * scale - 0.5f, &j, wy);
        for (int x = 0; x < size_px; ++x) {
            int i;
            float wx[3], a = 0;
            spline(((float)x + 0.5f) * scale - 0.5f, &i, wx);
            for (int n = 0; n < 3; ++n)
                for (int m = 0; m < 3; ++m)
                    a += wx[m] * wy[n] * picture_bit(bits, i + m - 1, j + n - 1);
            /* Dốc mép về khoảng 1 px màn hình: nét gọn mà không răng cưa. */
            a = (a - 0.5f) / scale + 0.5f;
            a = a < 0 ? 0 : a > 1 ? 1 : a;
            row[x] = lv_color_to_u16(lv_color_mix(fg, bg, (uint8_t)(a * 255)));
        }
    }
    lv_obj_remove_flag(canvas, LV_OBJ_FLAG_HIDDEN);
    lv_obj_invalidate(canvas);
    return true;
}
