#pragma once

#include "hud_state.h"

/* Thanh tiến độ tới chỗ rẽ: đầy dần trong TURN_PROGRESS_M mét cuối. Chặng ngắn
 * hơn (hai ngã rẽ sát nhau) thì tính từ lúc ngã rẽ đó trở thành ngã kế tiếp. */

#define TURN_PROGRESS_M 500

typedef struct {
    int turn;
    char street[HUD_STREET_MAX];
    int last_distance;
    int span; /* quãng ứng với cả thanh, mét; 0 = chưa có */
} turn_progress_t;

/* Trả 0..100, hoặc -1 khi còn xa / không dẫn đường (ẩn thanh). */
int turn_progress_update(turn_progress_t *ctx, const hud_state_t *state);
