#pragma once

#include "alert_sound.h"

typedef enum {
    SPEAKER_OFF = 0,
    SPEAKER_LOW,
    SPEAKER_MID,
    SPEAKER_HIGH,
} speaker_volume_t;

/* Board có loa không? false ⇒ các hàm dưới không làm gì. */
bool speaker_supported(void);

/* Gọi SAU touch_init() (dùng chung bus I2C) và SAU khi BLE đã khởi động (BLE
   cần khối RAM trong liền lớn). Lỗi thì chỉ mất tiếng, HUD vẫn chạy. */
void speaker_init(void);

void speaker_set_volume(speaker_volume_t volume);

/* Không chặn: đang phát dở thì âm mới xếp sau, tối đa một âm chờ. */
void speaker_play(sound_t sound);
