#pragma once

#include "hud_alerts.h"
#include "hud_state.h"

/* Quyết định KHI NÀO phát âm cảnh báo. Thuần logic, không đụng phần cứng nên
 * test được trên máy tính (test/host/alert_sound_test.c); phát ra loa là việc
 * của system/speaker.c.
 *
 * Nguyên tắc: kêu ít nhưng đúng lúc.
 *   - Mỗi cảnh báo kêu một lần khi mới hiện; camera kêu thêm một lần khi còn gần.
 *   - Vượt tốc phải kéo dài một chút mới kêu, rồi nhắc lại thưa.
 *   - Xe đứng yên thì im lặng. Biển mang tính thông tin không kêu. */

typedef enum {
    SOUND_NONE = 0,
    SOUND_OVERSPEED,
    SOUND_CAMERA,
    SOUND_CAMERA_NEAR,
    SOUND_HAZARD,
} sound_t;

#define SOUND_OVER_HOLD_MS    1000  /* vượt liên tục bấy lâu mới kêu */
#define SOUND_OVER_REPEAT_MS  10000 /* còn vượt thì nhắc lại */
#define SOUND_MIN_GAP_MS      1500  /* hai âm bất kỳ cách nhau ít nhất */
#define SOUND_NEAR_M          200
#define SOUND_FORGET_MS       10000 /* cảnh báo chớp tắt trong khoảng này vẫn là một */
#define SOUND_TRACKED         6

typedef struct {
    int kind, value, distance;
    bool announced, near_announced;
    int64_t seen_ms; /* 0 = ô trống */
} sound_track_t;

typedef struct {
    sound_track_t tracks[SOUND_TRACKED];
    int64_t over_since_ms; /* 0 = không vượt */
    int64_t last_over_ms;  /* 0 = chưa kêu trong lần vượt này */
    int64_t last_sound_ms; /* 0 = chưa kêu lần nào */
} alert_sound_t;

/* Gọi mỗi khi có snapshot mới. `alerts` là danh sách đã lọc theo cấu hình, tức
 * đúng những gì đang hiện trên màn. `now_ms` phải > 0. */
sound_t alert_sound_update(alert_sound_t *ctx, const hud_state_t *state,
                           const hud_alert_entry_t *alerts, int count, int64_t now_ms);
