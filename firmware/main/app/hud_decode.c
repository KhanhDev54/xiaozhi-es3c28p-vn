#include "hud_decode.h"

#include "cJSON.h"
#include <stdlib.h>
#include <string.h>
#ifdef ESP_PLATFORM
#include "esp_heap_caps.h"
#endif

void hud_state_reset(hud_state_t *state)
{
    memset(state, 0, sizeof(*state));
    /* §6: `-1` nghĩa là không có với dst/alrD, vì 0 mét vẫn là khoảng cách hợp
       lệ. Các field khác dùng `0`, đã do memset lo. */
    state->distance = -1;
    state->alert_distance = -1;
    state->alert_traffic_delay_min = -1;
}

bool hud_turn_known(int turn)
{
    return turn > HUD_TURN_NONE && turn < HUD_TURN_MAX;
}

bool hud_alert_known(int alert)
{
    return (alert > HUD_ALERT_NONE && alert < HUD_ALERT_KNOWN_MAX)
        || alert == HUD_ALERT_NARROW_BRIDGE;
}

int hud_remaining_metres(const hud_state_t *state)
{
    return state->remain_m;
}

/* Số quá lớn trong bản tin hỏng phải bị chặn ở đây: đổi thẳng double → int là
   hành vi không xác định, và INT_MAX làm tràn các phép cộng phía sau. */
#define NUMBER_MAX 100000000
static int to_int(double value)
{
    return value > NUMBER_MAX ? NUMBER_MAX : value < -NUMBER_MAX ? -NUMBER_MAX : (int)value;
}

static int get_int(const cJSON *root, const char *key, int fallback)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(root, key);
    return cJSON_IsNumber(item) ? to_int(item->valuedouble) : fallback;
}

/* Số hiệu hình dùng đủ 31 bit nên không được chặn như số đo. */
static int get_id(const cJSON *root, const char *key)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(root, key);
    return cJSON_IsNumber(item) ? item->valueint : 0;
}

static bool get_bool(const cJSON *root, const char *key)
{
    return get_int(root, key, 0) != 0;
}

static void get_string(const cJSON *root, const char *key, char *out, size_t size)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(root, key);
    if (!cJSON_IsString(item) || !item->valuestring) return;

    size_t length = strlen(item->valuestring);
    if (length >= size) {
        /* Cắt cho vừa buffer nhưng không được cắt giữa một ký tự UTF-8, nếu
           không màn hình sẽ hiện ký tự rác ở cuối tên đường. */
        length = size - 1;
        while (length > 0 && (item->valuestring[length] & 0xC0) == 0x80) length--;
    }
    memcpy(out, item->valuestring, length);
    out[length] = '\0';
}

/* Hai ô: hình đang hiện không bị ghi đè trong lúc nhận hình kế tiếp. Chỉ cấp
   khi có app gửi hình, và ưu tiên PSRAM vì RAM trong rất chật. */
#define PIC_PART_BYTES (HUD_PIC_BYTES / HUD_PIC_PARTS)
typedef struct {
    int id;
    unsigned parts; /* bit i = đã nhận mảnh i */
    uint8_t data[HUD_PIC_BYTES];
} picture_t;
static picture_t *pictures;
static int picture_shown; /* ô mà state gần nhất nhắc tới */

static picture_t *alloc_pictures(void)
{
#ifdef ESP_PLATFORM
    return heap_caps_calloc_prefer(2, sizeof(picture_t), 2, MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT,
                                   MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
#else
    return calloc(2, sizeof(picture_t));
#endif
}

static int base64_value(char c)
{
    if (c >= 'A' && c <= 'Z') return c - 'A';
    if (c >= 'a' && c <= 'z') return c - 'a' + 26;
    if (c >= '0' && c <= '9') return c - '0' + 52;
    return c == '+' ? 62 : c == '/' ? 63 : -1;
}

static const uint8_t *find_picture(int id)
{
    for (int i = 0; pictures && id > 0 && i < 2; ++i) {
        if (pictures[i].id != id || pictures[i].parts != (1u << HUD_PIC_PARTS) - 1) continue;
        picture_shown = i;
        return pictures[i].data;
    }
    return NULL;
}

/* {"t":"pic","id":N,"i":<mảnh>,"b":"<base64>"} — ghép đủ mảnh thì chờ state nhắc tới. */
static void store_picture(const cJSON *root)
{
    int id = get_id(root, "id"), part = get_int(root, "i", -1);
    const cJSON *b = cJSON_GetObjectItemCaseSensitive(root, "b");
    if (id <= 0 || part < 0 || part >= HUD_PIC_PARTS || !cJSON_IsString(b)
        || strlen(b->valuestring) != PIC_PART_BYTES / 3 * 4)
        return;
    for (const char *c = b->valuestring; *c; ++c)
        if (base64_value(*c) < 0) return;
    if (!pictures && !(pictures = alloc_pictures())) return;
    if (pictures[picture_shown].id == id) return; /* gửi lại hình đang hiện */

    picture_t *slot = &pictures[!picture_shown];
    if (slot->id != id) {
        slot->id = id;
        slot->parts = 0;
    }
    uint8_t *out = slot->data + part * PIC_PART_BYTES;
    for (const char *c = b->valuestring; *c; c += 4) {
        int v = base64_value(c[0]) << 18 | base64_value(c[1]) << 12
                | base64_value(c[2]) << 6 | base64_value(c[3]);
        *out++ = (uint8_t)(v >> 16);
        *out++ = (uint8_t)(v >> 8);
        *out++ = (uint8_t)v;
    }
    slot->parts |= 1u << part;
}

static void decode_lanes(const cJSON *root, hud_state_t *state)
{
    const cJSON *lanes = cJSON_GetObjectItemCaseSensitive(root, "lan");
    if (!cJSON_IsArray(lanes)) return;

    /* Mảng rỗng là tín hiệu xoá chỉ dẫn cũ, khác hẳn với việc thiếu key. */
    state->lanes_present = true;

    const cJSON *entry = NULL;
    cJSON_ArrayForEach(entry, lanes) {
        if (state->lane_count >= HUD_LANES_MAX) break;
        if (!cJSON_IsArray(entry) || cJSON_GetArraySize(entry) < 2) continue;

        const cJSON *directions = cJSON_GetArrayItem(entry, 0);
        const cJSON *selected = cJSON_GetArrayItem(entry, 1);
        if (!cJSON_IsNumber(directions) || !cJSON_IsNumber(selected)) continue;

        state->lanes[state->lane_count].directions = (uint8_t)to_int(directions->valuedouble);
        state->lanes[state->lane_count].selected = (uint8_t)to_int(selected->valuedouble);
        state->lane_count++;
    }
}

static void decode_alerts(const cJSON *root, hud_state_t *state)
{
    const cJSON *alerts = cJSON_GetObjectItemCaseSensitive(root, "alrs");
    if (!cJSON_IsArray(alerts)) return;

    state->alerts_present = true;

    const cJSON *entry = NULL;
    cJSON_ArrayForEach(entry, alerts) {
        if (state->alert_count >= HUD_ALERTS_MAX) break;
        if (!cJSON_IsObject(entry)) continue;

        hud_alert_entry_t *slot = &state->alerts[state->alert_count];
        /* Trong mảng, key loại là `k` — KHÔNG phải `t`, vì `t` là loại message
           ở envelope. */
        slot->kind = get_int(entry, "k", 0);
        slot->distance = get_int(entry, "d", -1);

        const cJSON *value = cJSON_GetObjectItemCaseSensitive(entry, "v");
        slot->has_value = cJSON_IsNumber(value);
        slot->value = slot->has_value ? to_int(value->valuedouble) : 0;
        slot->traffic_severity = slot->kind == HUD_ALERT_TRAFFIC_JAM
            ? get_int(entry, "s", 0) : 0;
        if (slot->traffic_severity < 1 || slot->traffic_severity > 5)
            slot->traffic_severity = 0;
        slot->traffic_delay_min = slot->kind == HUD_ALERT_TRAFFIC_JAM
            ? get_int(entry, "m", -1) : -1;
        if (slot->traffic_delay_min < 0) slot->traffic_delay_min = -1;

        state->alert_count++;
    }
}

bool hud_decode_state(const char *line, size_t length, hud_state_t *state)
{
    (void)length; /* hlp_core giao chuỗi đã có NUL và bị chặn độ dài */

    cJSON *root = cJSON_Parse(line);
    if (!root) return false;

    bool ok = false;
    const cJSON *version = cJSON_GetObjectItemCaseSensitive(root, "v");
    const cJSON *type = cJSON_GetObjectItemCaseSensitive(root, "t");

    /* §2: bỏ qua message có `v` không hỗ trợ và loại `t` chưa biết. */
    if (!cJSON_IsObject(root) || !cJSON_IsNumber(version) || version->valueint != 1
        || !cJSON_IsString(type)) {
        goto done;
    }
    if (!strcmp(type->valuestring, "pic")) store_picture(root);
    if (strcmp(type->valuestring, "s") != 0) goto done;

    /* Bắt buộc: Android bỏ hẳn field đang ở giá trị mặc định để tiết kiệm
       budget 512 byte, nên phải dựng lại từ đầu chứ không vá lên struct cũ. */
    hud_state_reset(state);

    state->nav = get_bool(root, "nav");
    state->speed = get_int(root, "spd", 0);
    state->limit = get_int(root, "lim", 0);
    state->over = get_bool(root, "over");
    state->over_present = cJSON_HasObjectItem(root, "over");
    state->turn = get_int(root, "trn", 0);
    state->turn_next = get_int(root, "trn2", 0);
    state->distance = get_int(root, "dst", -1);
    state->exit = get_int(root, "exit", 0);
    state->picture_id = get_id(root, "pic");
    state->picture = find_picture(state->picture_id);

    get_string(root, "st", state->street, sizeof(state->street));
    get_string(root, "st2", state->street_next, sizeof(state->street_next));
    get_string(root, "eta", state->eta, sizeof(state->eta));

    state->remain_min = get_int(root, "rmin", 0);

    /* `rm` là giá trị mét chính xác và có thẩm quyền; `rkm` chỉ để tương thích
       với producer cũ không thương lượng `rm`. */
    const cJSON *remain_m = cJSON_GetObjectItemCaseSensitive(root, "rm");
    if (cJSON_IsNumber(remain_m)) {
        state->remain_m = to_int(remain_m->valuedouble);
    } else {
        const cJSON *remain_km = cJSON_GetObjectItemCaseSensitive(root, "rkm");
        if (cJSON_IsNumber(remain_km))
            state->remain_m = to_int(remain_km->valuedouble * 1000.0 + 0.5);
    }

    state->avg_zone = get_bool(root, "avg");
    state->avg_left = get_int(root, "avgL", 0);
    state->avg_speed = get_int(root, "avgR", 0);
    state->avg_pct = get_int(root, "avgP", 0);

    state->alert = get_int(root, "alr", 0);
    state->alert_distance = get_int(root, "alrD", -1);
    const cJSON *alert_value = cJSON_GetObjectItemCaseSensitive(root, "alrV");
    state->alert_has_value = cJSON_IsNumber(alert_value);
    state->alert_value = state->alert_has_value ? to_int(alert_value->valuedouble) : 0;
    state->alert_traffic_severity = state->alert == HUD_ALERT_TRAFFIC_JAM
        ? get_int(root, "alrS", 0) : 0;
    if (state->alert_traffic_severity < 1 || state->alert_traffic_severity > 5)
        state->alert_traffic_severity = 0;
    state->alert_traffic_delay_min = state->alert == HUD_ALERT_TRAFFIC_JAM
        ? get_int(root, "alrM", -1) : -1;
    if (state->alert_traffic_delay_min < 0) state->alert_traffic_delay_min = -1;

    /* `ts` là uptime ms, có thể vượt INT_MAX sau ~25 ngày producer chạy liên
       tục, nên đọc qua double rồi mới thu về uint32. */
    const cJSON *ts = cJSON_GetObjectItemCaseSensitive(root, "ts");
    if (cJSON_IsNumber(ts) && ts->valuedouble > 0 && ts->valuedouble < 1e15)
        state->ts = (uint32_t)(uint64_t)ts->valuedouble;

    decode_lanes(root, state);
    decode_alerts(root, state);

    /* `alr`/`alrD`/`alrV` mirror `alrs[0]`. Khi producer phải cắt bớt vì giới
       hạn 512 byte, ba field đầu có thể vắng trong khi mảng vẫn còn — bù lại
       để renderer chỉ cần đọc một chỗ. */
    if (state->alert == HUD_ALERT_NONE && state->alert_count > 0) {
        state->alert = state->alerts[0].kind;
        state->alert_distance = state->alerts[0].distance;
        state->alert_has_value = state->alerts[0].has_value;
        state->alert_value = state->alerts[0].value;
        state->alert_traffic_severity = state->alerts[0].traffic_severity;
        state->alert_traffic_delay_min = state->alerts[0].traffic_delay_min;
    }

    ok = true;

done:
    cJSON_Delete(root);
    return ok;
}
