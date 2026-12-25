/* Host test: khi nào kêu (alert_sound.c) và thanh tiến độ rẽ (turn_progress.c). */
#include "alert_sound.h"
#include "turn_progress.h"

#include <assert.h>
#include <stdio.h>
#include <string.h>

static alert_sound_t ctx;
static int64_t now;

static sound_t step(int speed, int limit, int kind, int distance, int dt)
{
    now += dt;
    hud_state_t s = {.speed = speed, .limit = limit};
    hud_alert_entry_t a = {.kind = kind, .distance = distance};
    return alert_sound_update(&ctx, &s, &a, kind ? 1 : 0, now);
}

static void restart(void)
{
    memset(&ctx, 0, sizeof(ctx));
    now = 1000;
}

static hud_state_t nav(int turn, int distance, const char *street)
{
    hud_state_t s = {.nav = true, .turn = turn, .distance = distance};
    snprintf(s.street_next, sizeof(s.street_next), "%s", street);
    return s;
}

int main(void)
{
    /* Camera: một lần khi hiện, một lần khi gần, không lặp giữa chừng. */
    restart();
    assert(step(50, 60, HUD_ALERT_CAMERA_SPEED, 700, 0) == SOUND_CAMERA);
    for (int d = 680; d > SOUND_NEAR_M; d -= 20)
        assert(step(50, 60, HUD_ALERT_CAMERA_SPEED, d, 1500) == SOUND_NONE);
    assert(step(50, 60, HUD_ALERT_CAMERA_SPEED, 200, 1500) == SOUND_CAMERA_NEAR);
    assert(step(50, 60, HUD_ALERT_CAMERA_SPEED, 100, 1500) == SOUND_NONE);
    /* Camera kế tiếp cùng loại: khoảng cách nhảy lên. */
    assert(step(50, 60, HUD_ALERT_CAMERA_SPEED, 600, 1500) == SOUND_CAMERA);
    puts("ok camera báo hai nấc");

    /* Hiện ra khi đã sát: chỉ kêu một lần. */
    restart();
    assert(step(50, 60, HUD_ALERT_CAMERA_REDLIGHT, 120, 0) == SOUND_CAMERA_NEAR);
    assert(step(50, 60, HUD_ALERT_CAMERA_REDLIGHT, 90, 2000) == SOUND_NONE);
    puts("ok camera sát kêu một lần");

    /* Chớp tắt vài giây không kêu lại; biến mất lâu thì là cái mới. */
    restart();
    assert(step(40, 0, HUD_ALERT_POLICE, -1, 0) == SOUND_HAZARD);
    assert(step(40, 0, HUD_ALERT_NONE, -1, 3000) == SOUND_NONE);
    assert(step(40, 0, HUD_ALERT_POLICE, -1, 3000) == SOUND_NONE);
    assert(step(40, 0, HUD_ALERT_POLICE, -1, SOUND_FORGET_MS + 1) == SOUND_HAZARD);
    puts("ok cảnh báo chớp tắt");

    /* Vượt tốc: giữ 1 s mới kêu, nhắc mỗi 10 s, hết vượt thì đặt lại. */
    restart();
    assert(step(65, 60, 0, 0, 0) == SOUND_NONE);
    assert(step(65, 60, 0, 0, 500) == SOUND_NONE);
    assert(step(65, 60, 0, 0, 500) == SOUND_OVERSPEED);
    assert(step(65, 60, 0, 0, 9000) == SOUND_NONE);
    assert(step(65, 60, 0, 0, 1000) == SOUND_OVERSPEED);
    assert(step(58, 60, 0, 0, 2000) == SOUND_NONE);
    assert(step(65, 60, 0, 0, 500) == SOUND_NONE);
    assert(step(65, 60, 0, 0, 1000) == SOUND_OVERSPEED);
    puts("ok vượt tốc");

    /* Điện thoại gửi `over` theo ngưỡng người dùng ⇒ theo nó, không tự tính. */
    restart();
    hud_state_t tolerated = {.speed = 62, .limit = 60, .over_present = true};
    assert(alert_sound_update(&ctx, &tolerated, NULL, 0, 1000) == SOUND_NONE);
    assert(alert_sound_update(&ctx, &tolerated, NULL, 0, 5000) == SOUND_NONE);
    puts("ok ngưỡng vượt tốc của app");

    /* Camera hiện đúng lúc đang chờ giãn cách thì kêu bù, không mất. */
    restart();
    step(65, 60, 0, 0, 0);
    assert(step(65, 60, 0, 0, 1000) == SOUND_OVERSPEED);
    assert(step(65, 60, HUD_ALERT_CAMERA_SPEED, 500, 250) == SOUND_NONE);
    assert(step(65, 60, HUD_ALERT_CAMERA_SPEED, 480, 1300) == SOUND_CAMERA);
    puts("ok âm bị hoãn được phát bù");

    /* Đứng yên và biển thông tin: im lặng. */
    restart();
    assert(step(0, 60, HUD_ALERT_CAMERA_SPEED, 100, 0) == SOUND_NONE);
    assert(step(5, 60, HUD_ALERT_CAMERA_SPEED, 100, 2000) == SOUND_CAMERA_NEAR);
    assert(step(40, 60, HUD_ALERT_RESIDENTIAL_START, 100, 3000) == SOUND_NONE);
    puts("ok im lặng khi không cần");

    /* Thanh tiến độ. */
    turn_progress_t p = {0};
    hud_state_t s = nav(HUD_TURN_LEFT, 1200, "A");
    assert(turn_progress_update(&p, &s) == -1);
    s.distance = 500; assert(turn_progress_update(&p, &s) == 0);
    s.distance = 250; assert(turn_progress_update(&p, &s) == 50);
    s.distance = 0;   assert(turn_progress_update(&p, &s) == 100);
    /* Ngã kế tiếp chỉ cách 200 m: thanh bắt đầu lại từ 0. */
    s = nav(HUD_TURN_RIGHT, 200, "B");
    assert(turn_progress_update(&p, &s) == 0);
    s.distance = 100; assert(turn_progress_update(&p, &s) == 50);
    /* Hai ngã cùng hướng, cùng tên: nhận ra nhờ khoảng cách tăng vọt. */
    s.distance = 300; assert(turn_progress_update(&p, &s) == 0);
    s.nav = false;    assert(turn_progress_update(&p, &s) == -1);
    puts("ok thanh tiến độ rẽ");

    puts("ALERT SOUND: all tests passed");
    return 0;
}
