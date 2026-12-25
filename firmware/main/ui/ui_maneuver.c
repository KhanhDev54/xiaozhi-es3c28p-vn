#include "ui_maneuver.h"
#include "hud_state.h"

#include "esp_heap_caps.h"
#include <math.h>
#include <stdio.h>
#include <string.h>

LV_FONT_DECLARE(font_vn_16)
LV_FONT_DECLARE(font_vn_20)
LV_FONT_DECLARE(font_vn_26)

/* Mọi hình tả bằng đường gấp khúc có bề dày trong ô 64×64, rồi tô theo khoảng
 * cách từ điểm ảnh tới nét: mép mượt ở mọi cỡ và chỗ nối không gồ. */
#define STROKE 8.5f        /* đường cần đi */
#define SIDE_STROKE 6.5f   /* đường không đi vào */
#define HEAD_LEN 19.0f
#define HEAD_HALF 14.5f
#define HEAD_NOTCH 5.0f    /* đuôi đầu mũi tên khuyết vào */
#define CORNER 1.6f        /* bo góc đầu mũi tên */
#define HALO 1.8f          /* khe nền tách nét sáng khỏi nét mờ */
#define RING_R 14.5f       /* tới giữa nét */
#define RING_STROKE 7.0f
#define RING_ARM 23.5f     /* đầu ngoài của các nhánh không đi */
#define RING_HEAD_LEN 13.5f
#define RING_HEAD_HALF 11.0f

/* Một canvas RGB565 duy nhất: chỉ ô ngã rẽ chính dùng tới. Buffer nằm
 * ở PSRAM, KHÔNG được khai báo static: RAM trong chỉ còn khối liền ~31 KB mà
 * BLE controller cần đúng 30 KB lúc khởi động — bản static 8 KB làm BLE_INIT
 * "Malloc failed" rồi reboot vòng (HUD nhấp nháy). */
static lv_draw_buf_t maneuver_buf;
static void *pixels;
static int size_px = UI_MANEUVER_UNIT;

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
        case 0:
        case 2:  return 270;
        default: return 135;
        }
    default:
        return -1;
    }
}

typedef struct { float x, y; } vec_t;

#define PATH_POINTS 40
#define SIDES_MAX 9 /* vòng tròn + 8 nhánh */
typedef struct {
    vec_t p[PATH_POINTS];
    int n;
    float half; /* nửa bề dày */
} path_t;

typedef struct {
    path_t main;
    path_t side[SIDES_MAX]; /* các đường không đi vào, tô mờ */
    int sides;
    vec_t head[4];         /* đỉnh, cánh, khuyết, cánh; đã thu vào CORNER để bo góc */
    bool has_head, pin;    /* pin = điểm đến */
} shape_t;

static vec_t direction(float deg)
{
    float a = deg * (float)M_PI / 180.0f;
    return (vec_t){cosf(a), sinf(a)};
}

static void add(path_t *path, float x, float y)
{
    if (path->n < PATH_POINTS) path->p[path->n++] = (vec_t){x, y};
}

/* Nối các đỉnh, bo mỗi góc bằng cung bán kính `r`. */
static void rounded(path_t *path, const vec_t *v, int n, float r)
{
    enum { STEPS = 10 };
    add(path, v[0].x, v[0].y);
    for (int i = 1; i < n - 1; ++i) {
        float in = atan2f(v[i].y - v[i - 1].y, v[i].x - v[i - 1].x);
        float turn = remainderf(atan2f(v[i + 1].y - v[i].y, v[i + 1].x - v[i].x) - in,
                                2 * (float)M_PI);
        float back = r * tanf(fabsf(turn) / 2), chord = 2 * r * sinf(fabsf(turn) / (2 * STEPS));
        float x = v[i].x - cosf(in) * back, y = v[i].y - sinf(in) * back;
        add(path, x, y);
        for (int k = 0; k < STEPS; ++k) {
            float h = in + turn * ((float)k + 0.5f) / STEPS;
            add(path, x += cosf(h) * chord, y += sinf(h) * chord);
        }
    }
    add(path, v[n - 1].x, v[n - 1].y);
}

static path_t *new_side(shape_t *s, float width)
{
    path_t *side = &s->side[s->sides < SIDES_MAX ? s->sides++ : SIDES_MAX - 1];
    side->n = 0;
    side->half = width / 2;
    return side;
}

static void side_line(shape_t *s, float ax, float ay, float bx, float by)
{
    path_t *side = new_side(s, SIDE_STROKE);
    add(side, ax, ay);
    add(side, bx, by);
}

/* Đặt đầu mũi tên theo hướng đoạn cuối của đường, đỉnh cách điểm cuối `len`. */
static void put_head(shape_t *s, float len, float half, float notch)
{
    vec_t e = s->main.p[s->main.n - 1], b = s->main.p[s->main.n - 2];
    float d = hypotf(e.x - b.x, e.y - b.y);
    vec_t u = {(e.x - b.x) / d, (e.y - b.y) / d};
    const vec_t v[4] = {{len, 0}, {0, half}, {notch, 0}, {0, -half}}; /* dọc, ngang */
    for (int i = 0; i < 4; ++i) {
        /* Thu hai cạnh kề vào CORNER rồi lấy giao điểm. */
        vec_t a = v[(i + 3) % 4], c = v[i], n = v[(i + 1) % 4];
        float l1 = hypotf(c.x - a.x, c.y - a.y), l2 = hypotf(n.x - c.x, n.y - c.y);
        vec_t d1 = {(c.x - a.x) / l1, (c.y - a.y) / l1}, d2 = {(n.x - c.x) / l2, (n.y - c.y) / l2};
        float k = CORNER / (d1.x * d2.y - d1.y * d2.x);
        float x = c.x + (d2.x - d1.x) * k, y = c.y + (d2.y - d1.y) * k;
        s->head[i] = (vec_t){e.x + u.x * x - u.y * y, e.y + u.y * x + u.x * y};
    }
    s->has_head = true;
    /* Thân chui vào dưới đầu mũi tên. */
    float in = notch + 1;
    s->main.p[s->main.n - 1] = (vec_t){e.x + u.x * in, e.y + u.y * in};
}

/* Dời tâm ngược phía lối ra để chừa chỗ cho mũi tên. */
static vec_t ring_center(int exit_angle)
{
    vec_t d = direction((float)exit_angle);
    return (vec_t){32 - 5.5f * d.x, 32 - (d.y < 0 ? 4.5f * d.y : 0)};
}

/* Vẽ cả các nhánh đi NGANG QUA trước lối ra: đếm nhánh là biết ra lối nào.
   Bản đồ chỉ cho số lối ra nên các nhánh được chia đều. `exit` âm = không biết
   cả hướng lẫn số. */
static void roundabout_shape(shape_t *s, int exit_angle, int exit)
{
    vec_t c = ring_center(exit_angle), d = direction((float)exit_angle);
    int sweep = (90 - exit_angle + 360) % 360;
    path_t *ring = new_side(s, SIDE_STROKE);
    for (int i = 0; i <= 32; ++i) {
        vec_t o = direction((float)i * 360 / 32);
        add(ring, c.x + o.x * RING_R, c.y + o.y * RING_R);
    }
    for (int i = 1; i < exit && i < SIDES_MAX; ++i) {
        vec_t o = direction(90 - (float)sweep * i / exit);
        side_line(s, c.x + o.x * RING_R, c.y + o.y * RING_R, c.x + o.x * RING_ARM,
                  c.y + o.y * RING_ARM);
    }
    s->main.half = RING_STROKE / 2;
    add(&s->main, c.x, 60);
    /* Chưa biết ra lối nào: chỉ vẽ mũi tên chạy trong vòng, không trỏ bừa ra một lối. */
    if (exit < 0) sweep = 225;
    /* Đi ngược chiều kim đồng hồ từ nhánh vào (90°) tới lối ra. */
    int steps = sweep / 12;
    for (int i = 0; i <= steps; ++i) {
        vec_t o = direction(90 - (float)sweep * i / steps);
        add(&s->main, c.x + o.x * RING_R, c.y + o.y * RING_R);
    }
    if (exit < 0) {
        put_head(s, RING_HEAD_LEN, RING_HEAD_HALF, HEAD_NOTCH * 0.6f);
        return;
    }
    /* Đỉnh cách mép ô 2 đơn vị theo trục chính của lối ra. */
    float reach = d.x < -0.5f ? (c.x - 2) / -d.x : d.x > 0.5f ? (62 - c.x) / d.x : c.y - 2;
    if (reach > 36) reach = 36;
    add(&s->main, c.x + d.x * (reach - RING_HEAD_LEN), c.y + d.y * (reach - RING_HEAD_LEN));
    put_head(s, RING_HEAD_LEN, RING_HEAD_HALF, HEAD_NOTCH * 0.6f);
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

/* Các hình dựng cho phía TRÁI; bên gọi lật lại cho phía phải. */
static bool turn_shape(shape_t *s, int turn)
{
#define ROUNDED(r, ...) do { const vec_t v[] = {__VA_ARGS__}; \
        rounded(&s->main, v, sizeof(v) / sizeof(v[0]), r); } while (0)
    s->main.half = STROKE / 2;
    switch (turn) {
    case HUD_TURN_CONTINUE:
        ROUNDED(1, {32, 59}, {32, 21});
        break;
    case HUD_TURN_LEFT:
    case HUD_TURN_RIGHT:
        ROUNDED(11, {47, 59}, {47, 23}, {21, 23});
        break;
    /* Chếch và ngoặt: vẽ thêm đường thẳng để thấy góc rẽ là nông hay gắt. */
    case HUD_TURN_SLIGHT_LEFT:
    case HUD_TURN_SLIGHT_RIGHT:
        side_line(s, 43, 36, 43, 6);
        ROUNDED(12, {43, 59}, {43, 39}, {23, 19});
        break;
    case HUD_TURN_SHARP_LEFT:
    case HUD_TURN_SHARP_RIGHT:
        side_line(s, 47, 30, 47, 6);
        ROUNDED(4, {47, 59}, {47, 18}, {23, 38});
        break;
    case HUD_TURN_U_TURN:
    case HUD_TURN_U_TURN_RIGHT:
        side_line(s, 48, 30, 48, 5);
        ROUNDED(13.9f, {48, 59}, {48, 17}, {20, 17}, {20, 41});
        break;
    /* Giữ làn: hai nhánh ngang hàng, cùng cong ra. */
    case HUD_TURN_KEEP_LEFT:
    case HUD_TURN_KEEP_RIGHT: {
        static const vec_t other[] = {{33, 48}, {33, 42}, {50, 25}, {50, 7}};
        rounded(new_side(s, SIDE_STROKE), other, 4, 8);
        ROUNDED(8, {33, 59}, {33, 44}, {16, 27}, {16, 21});
        break;
    }
    /* Lối ra: đường chính chạy thẳng hết ô, nhánh ra tách sang bên. */
    case HUD_TURN_EXIT_LEFT:
    case HUD_TURN_EXIT_RIGHT:
        side_line(s, 48, 59, 48, 5);
        ROUNDED(12, {48, 59}, {48, 46}, {23, 21});
        break;
    case HUD_TURN_ARRIVE:
        s->pin = true;
        return true;
    default:
        return false;
    }
#undef ROUNDED
    put_head(s, HEAD_LEN, HEAD_HALF, HEAD_NOTCH);
    return true;
}

static bool mirrored_turn(int turn)
{
    return turn == HUD_TURN_RIGHT || turn == HUD_TURN_SLIGHT_RIGHT || turn == HUD_TURN_SHARP_RIGHT
           || turn == HUD_TURN_U_TURN_RIGHT || fork_side(turn) > 0;
}

static float segment_distance2(vec_t p, vec_t a, vec_t b)
{
    float dx = b.x - a.x, dy = b.y - a.y, len = dx * dx + dy * dy;
    float t = len > 0 ? ((p.x - a.x) * dx + (p.y - a.y) * dy) / len : 0;
    t = t < 0 ? 0 : t > 1 ? 1 : t;
    float ex = p.x - a.x - t * dx, ey = p.y - a.y - t * dy;
    return ex * ex + ey * ey;
}

/* Khoảng cách tới mép nét; âm = nằm trong. */
static float path_distance(const path_t *path, vec_t p)
{
    float best = 1e9f;
    for (int i = 1; i < path->n; ++i) {
        float d = segment_distance2(p, path->p[i - 1], path->p[i]);
        if (d < best) best = d;
    }
    return sqrtf(best) - path->half;
}

static float head_distance(const vec_t *q, vec_t p)
{
    float best = 1e9f;
    bool inside = false;
    for (int i = 0; i < 4; ++i) {
        vec_t a = q[i], b = q[(i + 1) % 4];
        float d = segment_distance2(p, a, b);
        if (d < best) best = d;
        if ((a.y > p.y) != (b.y > p.y)
            && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x)
            inside = !inside;
    }
    float d = sqrtf(best);
    return (inside ? -d : d) - CORNER;
}

/* Ghim: bao của vòng tròn lớn và chấm nhỏ ở mũi, khoét lỗ. */
static float pin_distance(vec_t p)
{
    const float r1 = 19, r2 = 2.5f, h = 34;
    float x = fabsf(p.x - 32), y = p.y - 23;
    float hole = 7.5f - hypotf(x, y);
    float b = (r1 - r2) / h, a = sqrtf(1 - b * b), k = y * a - x * b, d;
    if (k < 0) d = hypotf(x, y) - r1;
    else if (k > a * h) d = hypotf(x, y - h) - r2;
    else d = x * a + y * b - r1;
    return d > hole ? d : hole;
}

static uint8_t coverage(float distance, float scale)
{
    float a = 0.5f - distance * scale;
    return a <= 0 ? 0 : a >= 1 ? 255 : (uint8_t)(a * 255);
}

static uint16_t *pixel_row(int y)
{
    return (uint16_t *)(maneuver_buf.data + y * maneuver_buf.header.stride);
}

static void paint(const shape_t *s, bool mirror, lv_color_t fg, lv_color_t dim, lv_color_t bg)
{
    float scale = (float)size_px / UI_MANEUVER_UNIT;
    for (int y = 0; y < size_px; ++y) {
        uint16_t *row = pixel_row(y);
        for (int x = 0; x < size_px; ++x) {
            vec_t p = {((float)x + 0.5f) / scale, ((float)y + 0.5f) / scale};
            float d;
            if (s->pin) {
                d = pin_distance(p);
            } else {
                d = path_distance(&s->main, p);
                if (s->has_head) d = fminf(d, head_distance(s->head, p));
            }
            lv_color_t c = bg;
            if (s->sides) {
                float side = 1e9f;
                for (int i = 0; i < s->sides; ++i) side = fminf(side, path_distance(&s->side[i], p));
                c = lv_color_mix(dim, c, coverage(side, scale));
                c = lv_color_mix(bg, c, coverage(d - HALO, scale));
            }
            c = lv_color_mix(fg, c, coverage(d, scale));
            row[mirror ? size_px - 1 - x : x] = lv_color_to_u16(c);
        }
    }
}

static void draw_exit_number(lv_obj_t *canvas, vec_t center, int exit, lv_color_t fg)
{
    char text[4];
    snprintf(text, sizeof(text), "%d", exit);
    lv_layer_t layer;
    lv_canvas_init_layer(canvas, &layer);
    lv_draw_label_dsc_t label;
    lv_draw_label_dsc_init(&label);
    label.text = text;
    label.text_local = 1;
    const lv_font_t *font = size_px >= 110 ? &font_vn_26 : size_px >= 80 ? &font_vn_20
                                                                         : &font_vn_16;
    label.font = font;
    label.color = fg;
    label.align = LV_TEXT_ALIGN_CENTER;
    float scale = (float)size_px / UI_MANEUVER_UNIT;
    int h = font->line_height, half = (int)lroundf(10 * scale);
    int cx = (int)lroundf(center.x * scale), cy = (int)lroundf(center.y * scale);
    lv_area_t area = {cx - half, cy - h / 2, cx + half, cy - h / 2 + h};
    lv_draw_label(&layer, &label, &area);
    lv_canvas_finish_layer(canvas, &layer);
}

/* Hình đang nằm trong canvas. Tô lại tốn vài chục ms nên chỉ làm khi có đổi. */
typedef struct {
    int turn, exit, picture;
    int fg, dim, bg; /* RGB565; toàn int để memcmp không vướng byte đệm */
} drawn_t;
static drawn_t drawn;

/* Trả true nếu canvas đã đúng hình này. */
static bool already_drawn(drawn_t want)
{
    if (!memcmp(&drawn, &want, sizeof(want))) return true;
    drawn = want;
    return false;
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
    memset(&drawn, 0, sizeof(drawn));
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
    shape_t shape = {0};
    int angle = ui_maneuver_roundabout_exit_angle(turn, exit);
    if (!maneuver_buf.data || (angle < 0 && !turn_shape(&shape, turn))) {
        lv_obj_add_flag(canvas, LV_OBJ_FLAG_HIDDEN);
        return false;
    }
    if (!already_drawn((drawn_t){.turn = turn, .exit = exit, .fg = lv_color_to_u16(fg),
                                 .dim = lv_color_to_u16(dim), .bg = lv_color_to_u16(bg)})) {
        if (angle >= 0) roundabout_shape(&shape, angle, turn == HUD_TURN_ROUNDABOUT && exit < 1 ? -1 : exit);
        paint(&shape, mirrored_turn(turn), fg, dim, bg);
        if (angle >= 0 && exit > 0 && exit < 10) draw_exit_number(canvas, ring_center(angle), exit, fg);
        lv_obj_invalidate(canvas);
    }
    lv_obj_remove_flag(canvas, LV_OBJ_FLAG_HIDDEN);
    return true;
}

static float picture_alpha(const uint8_t *data, int x, int y)
{
    if (x < 0 || y < 0 || x >= HUD_PIC_SIZE || y >= HUD_PIC_SIZE) return 0;
    int i = y * HUD_PIC_SIZE + x;
    return (float)(i % 2 ? data[i / 2] & 15 : data[i / 2] >> 4) / 15.0f;
}

bool ui_maneuver_draw_picture(lv_obj_t *canvas, const uint8_t *data, int id, lv_color_t fg,
                              lv_color_t bg)
{
    if (!data || !maneuver_buf.data) return false;
    if (!already_drawn((drawn_t){.picture = id, .fg = lv_color_to_u16(fg),
                                 .bg = lv_color_to_u16(bg)})) {
        float scale = (float)HUD_PIC_SIZE / size_px;
        float sharpen = scale < 1 ? 1 / scale : 1;
        for (int y = 0; y < size_px; ++y) {
            uint16_t *row = pixel_row(y);
            float v = ((float)y + 0.5f) * scale - 0.5f;
            int j = (int)floorf(v);
            float fy = v - (float)j;
            for (int x = 0; x < size_px; ++x) {
                float u = ((float)x + 0.5f) * scale - 0.5f;
                int i = (int)floorf(u);
                float fx = u - (float)i;
                float a = (picture_alpha(data, i, j) * (1 - fx)
                           + picture_alpha(data, i + 1, j) * fx) * (1 - fy)
                          + (picture_alpha(data, i, j + 1) * (1 - fx)
                             + picture_alpha(data, i + 1, j + 1) * fx) * fy;
                /* Phóng to làm mép nhoè ra; dốc lại về khoảng 1 px màn hình. */
                a = (a - 0.5f) * sharpen + 0.5f;
                a = a < 0 ? 0 : a > 1 ? 1 : a;
                row[x] = lv_color_to_u16(lv_color_mix(fg, bg, (uint8_t)(a * 255)));
            }
        }
        lv_obj_invalidate(canvas);
    }
    lv_obj_remove_flag(canvas, LV_OBJ_FLAG_HIDDEN);
    return true;
}
