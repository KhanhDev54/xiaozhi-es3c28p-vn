#include "hlp_core.h"
#include "hlp_messages.h"
#include "hlp_device_config.h"
#include "hud_decode.h"
#include "cJSON.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static char sent[HLP_MAX_FRAME];
static unsigned states;

bool hlp_device_config_handle(const cJSON *root, hlp_send_line_t send, void *user)
{
    (void)root;
    (void)send;
    (void)user;
    return false;
}

static void capture(const char *line, void *user)
{
    (void)user;
    assert(strlen(line) + 1 <= HLP_MAX_FRAME);
    strcpy(sent, line);
}

static void state(const char *line, size_t length, void *user)
{
    (void)line;
    (void)length;
    (void)user;
    ++states;
}

static void receive(const char *line, size_t length, void *user)
{
    hlp_handle_line(line, length, capture, state, user);
}

int main(void)
{
    hlp_send_dev(capture, NULL, "ble", "WazeHUD", "0.1.0", 4);
    cJSON *dev = cJSON_Parse(sent);
    assert(dev);
    cJSON *fields = cJSON_GetObjectItemCaseSensitive(
        cJSON_GetObjectItemCaseSensitive(dev, "want"), "fields");
    const char *required[] = {"lan", "rm", "rkm", "alrs", "alrS", "alrM"};
    for (size_t i = 0; i < sizeof(required) / sizeof(required[0]); ++i) {
        bool found = false;
        cJSON *field;
        cJSON_ArrayForEach(field, fields) {
            if (cJSON_IsString(field) && !strcmp(field->valuestring, required[i]))
                found = true;
        }
        assert(found);
    }
    cJSON_Delete(dev);

    hlp_rx_t rx;
    hlp_rx_init(&rx, receive, NULL);
    const char ping[] = "{\"v\":1,\"t\":\"ping\"}\n";
    for (size_t i = 0; i < strlen(ping); ++i)
        hlp_rx_feed(&rx, (const uint8_t *)ping + i, 1);
    assert(!strcmp(sent, "{\"v\":1,\"t\":\"pong\"}"));

    const char partial[] = "{\"v\":1,\"t\":\"s\"";
    hlp_rx_feed(&rx, (const uint8_t *)partial, strlen(partial));
    /* A new BLE generation must discard the previous partial frame. */
    hlp_rx_init(&rx, receive, NULL);
    const char snapshot[] = "{\"v\":1,\"t\":\"s\",\"spd\":42}\n";
    hlp_rx_feed(&rx, (const uint8_t *)snapshot, strlen(snapshot));
    assert(states == 1);
    /* Hình chỗ rẽ: đi cùng đường với state, đủ mảnh mới dùng được.
       Số hiệu là mã băm 31 bit, hai số lớn sát nhau vẫn phải là hai hình. */
    enum { CHARS = HUD_PIC_BYTES / HUD_PIC_PARTS / 3 * 4 };
    char pic[HLP_MAX_FRAME], bits[CHARS + 1];
    hud_state_t s;
    const char with[] = "{\"v\":1,\"t\":\"s\",\"nav\":1,\"pic\":2000000007}";
    const char other[] = "{\"v\":1,\"t\":\"s\",\"nav\":1,\"pic\":2000000008}";
    memset(bits, 'A', CHARS);
    bits[CHARS] = 0;
#define PIC(id, part) snprintf(pic, sizeof(pic), \
        "{\"v\":1,\"t\":\"pic\",\"id\":%d,\"i\":%d,\"b\":\"%s\"}", id, part, bits)
    for (int i = 0; i < HUD_PIC_PARTS; ++i) {
        assert(hud_decode_state(with, strlen(with), &s) && !s.picture);
        bits[0] = i ? 'A' : 'g';
        PIC(2000000007, i);
        assert(!hud_decode_state(pic, strlen(pic), &s));
    }
    hlp_rx_feed(&rx, (const uint8_t *)pic, strlen(pic));
    hlp_rx_feed(&rx, (const uint8_t *)"\n", 1);
    assert(states == 2);
    assert(hud_decode_state(with, strlen(with), &s) && s.picture && s.picture[0] == 0x80
           && s.picture[HUD_PIC_BYTES - 1] == 0);
    const uint8_t *shown = s.picture;
    bits[0] = '/';
    for (int i = 0; i < HUD_PIC_PARTS; ++i) { /* mảnh 3 hỏng: chưa có hình 8, hình 7 còn nguyên */
        bits[9] = i == 3 ? '*' : 'A';
        PIC(2000000008, i);
        assert(!hud_decode_state(pic, strlen(pic), &s));
    }
    assert(hud_decode_state(other, strlen(other), &s) && !s.picture && shown[0] == 0x80);
    bits[9] = 'A';
    PIC(2000000008, 3);
    assert(!hud_decode_state(pic, strlen(pic), &s));
    assert(hud_decode_state(other, strlen(other), &s) && s.picture && s.picture != shown
           && s.picture[0] == 0xfc);
    /* Số vô lý trong bản tin hỏng không được thành số tràn. */
    const char wild[] = "{\"v\":1,\"t\":\"s\",\"spd\":1e300,\"dst\":-1e300,\"rkm\":1e300,"
                        "\"lan\":[[1e300,-5]],\"alrs\":[{\"k\":2,\"d\":99999999999}],\"ts\":4294967297}";
    assert(hud_decode_state(wild, strlen(wild), &s) && s.speed == 100000000
           && s.distance == -100000000 && s.remain_m == 100000000
           && s.alerts[0].distance == 100000000 && s.ts == 1);
    puts("Protocol: negotiation, fragmented ping, receiver reset passed");
    return 0;
}
