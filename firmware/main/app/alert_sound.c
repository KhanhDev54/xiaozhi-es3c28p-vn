#include "alert_sound.h"

#include <stddef.h>

/* Cùng một cảnh báo thì khoảng cách chỉ giảm dần; tăng quá mức này là cái khác. */
#define DISTANCE_JUMP_M 150

static sound_t sound_for(int kind)
{
    switch (kind) {
    case HUD_ALERT_CAMERA_SPEED:
    case HUD_ALERT_CAMERA_REDLIGHT:
    case HUD_ALERT_CAMERA_PHONE:
    case HUD_ALERT_CAMERA_SEATBELT:
    case HUD_ALERT_CAMERA_DISTANCE:
    case HUD_ALERT_CAMERA_BUS_LANE:
    case HUD_ALERT_CAMERA_NOISE:
    case HUD_ALERT_CAMERA_STOP_SIGN:
        return SOUND_CAMERA;
    case HUD_ALERT_POLICE:
    case HUD_ALERT_HAZARD:
    case HUD_ALERT_ACCIDENT:
    case HUD_ALERT_ROAD_CLOSED:
    case HUD_ALERT_SPEED_DROP:
    case HUD_ALERT_RAILWAY:
    case HUD_ALERT_STOPPED_VEHICLE:
    case HUD_ALERT_CONSTRUCTION:
    case HUD_ALERT_POTHOLE:
    case HUD_ALERT_BLOCKED_LANE:
    case HUD_ALERT_DANGEROUS_ROAD:
    case HUD_ALERT_ANIMAL:
    case HUD_ALERT_OBJECT_ON_ROAD:
    case HUD_ALERT_FLOOD:
    case HUD_ALERT_SLIPPERY_ROAD:
    case HUD_ALERT_SCHOOL_ZONE:
    case HUD_ALERT_DANGEROUS_CURVE:
    case HUD_ALERT_NARROW_BRIDGE:
        return SOUND_HAZARD;
    default:
        return SOUND_NONE;
    }
}

static sound_track_t *find_track(alert_sound_t *ctx, const hud_alert_entry_t *a, int64_t now)
{
    sound_track_t *oldest = &ctx->tracks[0];
    int value = a->has_value ? a->value : 0;
    for (int i = 0; i < SOUND_TRACKED; ++i) {
        sound_track_t *t = &ctx->tracks[i];
        bool alive = t->seen_ms && now - t->seen_ms <= SOUND_FORGET_MS;
        bool moved_away = a->distance >= 0 && t->distance >= 0
                          && a->distance > t->distance + DISTANCE_JUMP_M;
        if (alive && t->kind == a->kind && t->value == value && !moved_away) return t;
        if (t->seen_ms < oldest->seen_ms) oldest = t;
    }
    *oldest = (sound_track_t){.kind = a->kind, .value = value};
    return oldest;
}

sound_t alert_sound_update(alert_sound_t *ctx, const hud_state_t *s,
                           const hud_alert_entry_t *alerts, int count, int64_t now)
{
    bool over = s->speed > 0 && hud_over_limit(s);
    if (!over) ctx->over_since_ms = ctx->last_over_ms = 0;
    else if (!ctx->over_since_ms) ctx->over_since_ms = now;

    bool may_play = s->speed > 0
                    && (!ctx->last_sound_ms || now - ctx->last_sound_ms >= SOUND_MIN_GAP_MS);

    /* Chọn một âm quan trọng nhất; âm chưa được phát giữ nguyên cờ để lượt sau
       còn cơ hội. Thứ tự: camera sát bên > camera mới > vượt tốc > nguy hiểm. */
    sound_track_t *camera_near = NULL, *camera = NULL, *hazard = NULL;
    for (int i = 0; i < count; ++i) {
        sound_t kind_sound = sound_for(alerts[i].kind);
        if (kind_sound == SOUND_NONE) continue;
        sound_track_t *t = find_track(ctx, &alerts[i], now);
        t->seen_ms = now;
        t->distance = alerts[i].distance;
        bool near = t->distance >= 0 && t->distance <= SOUND_NEAR_M;
        if (kind_sound == SOUND_HAZARD) {
            if (!t->announced && !hazard) hazard = t;
        } else if (near && !t->near_announced) {
            if (!camera_near) camera_near = t;
        } else if (!t->announced && !camera) {
            camera = t;
        }
    }
    if (!may_play) return SOUND_NONE;

    bool over_due = ctx->over_since_ms && now - ctx->over_since_ms >= SOUND_OVER_HOLD_MS
                    && (!ctx->last_over_ms || now - ctx->last_over_ms >= SOUND_OVER_REPEAT_MS);
    sound_t sound = SOUND_NONE;
    if (camera_near) {
        /* Hiện ra khi đã ở sát thì gộp hai lần báo làm một. */
        camera_near->announced = camera_near->near_announced = true;
        sound = SOUND_CAMERA_NEAR;
    } else if (camera) {
        camera->announced = true;
        sound = SOUND_CAMERA;
    } else if (over_due) {
        ctx->last_over_ms = now;
        sound = SOUND_OVERSPEED;
    } else if (hazard) {
        hazard->announced = true;
        sound = SOUND_HAZARD;
    }
    if (sound != SOUND_NONE) ctx->last_sound_ms = now;
    return sound;
}
