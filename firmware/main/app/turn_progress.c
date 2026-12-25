#include "turn_progress.h"

#include <stdio.h>
#include <string.h>

#define NEW_LEG_JUMP_M 50 /* khoảng cách tăng vọt ⇒ đã qua ngã rẽ, sang chặng mới */

int turn_progress_update(turn_progress_t *ctx, const hud_state_t *s)
{
    if (!s->nav || s->distance < 0 || (!hud_turn_known(s->turn) && !s->picture)) {
        ctx->span = 0;
        return -1;
    }
    bool new_leg = !ctx->span || s->turn != ctx->turn || strcmp(s->street_next, ctx->street)
                   || s->distance > ctx->last_distance + NEW_LEG_JUMP_M;
    if (new_leg) {
        ctx->turn = s->turn;
        snprintf(ctx->street, sizeof(ctx->street), "%s", s->street_next);
        ctx->span = s->distance < 1 ? 1 : s->distance;
    }
    ctx->last_distance = s->distance;

    if (s->distance > TURN_PROGRESS_M) return -1;
    int span = ctx->span > TURN_PROGRESS_M ? TURN_PROGRESS_M : ctx->span;
    int pct = 100 - s->distance * 100 / span;
    return pct < 0 ? 0 : pct;
}
