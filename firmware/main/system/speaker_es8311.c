/* Loa của ES3C28P: codec ES8311 (I2C 0x18, chung bus với cảm ứng) + I2S0.
 *
 * Chân và cực tính chân bật khuếch đại lấy từ firmware Xiaozhi đã chạy trên
 * chính board này. Component es8311 trong registry của Espressif chặn IDF 6
 * (dùng driver I2C cũ) nên ở đây tự ghi thanh ghi; giá trị theo driver tham
 * chiếu của Espressif (esp-bsp, Apache-2.0) cho MCLK = 256 × 24 kHz.
 *
 * Kênh I2S chỉ tồn tại trong lúc phát: RAM trong rất chật (xem ui_maneuver.c)
 * nên không giữ bộ đệm DMA khi im lặng. Khuếch đại cũng chỉ bật lúc đó, loa
 * không xì nền.
 */

#include "speaker.h"

#include "driver/gpio.h"
#include "driver/i2c_master.h"
#include "driver/i2s_std.h"
#include "esp_check.h"
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"

#include <math.h>
#include <stdatomic.h>

#define PIN_MCLK 4
#define PIN_BCLK 5
#define PIN_WS   7
#define PIN_DOUT 8
#define PIN_AMP  1 /* mức thấp = bật khuếch đại */

#define CODEC_ADDR   0x18
#define SAMPLE_RATE  24000
#define FRAMES       240 /* 10 ms */
#define DMA_BUFFERS  4
#define FADE_FRAMES  120 /* 5 ms: vào/ra êm, không lách cách */
#define WRITE_TIMEOUT_MS 200

static const char *TAG = "speaker";
static i2c_master_dev_handle_t codec;
static QueueHandle_t queue;
static _Atomic int volume = SPEAKER_MID;

typedef struct {
    uint16_t hz; /* 0 = lặng */
    uint16_t ms;
} note_t;

/* Kết thúc bằng ms = 0. */
static const note_t OVERSPEED[] = {{1900, 90}, {0, 70}, {1900, 90}, {0, 0}};
static const note_t CAMERA[] = {{1050, 140}, {1570, 200}, {0, 0}};
static const note_t CAMERA_NEAR[] = {{1570, 90}, {0, 50}, {1570, 90}, {0, 50}, {1570, 160}, {0, 0}};
static const note_t HAZARD[] = {{880, 220}, {0, 0}};

static const note_t *notes_for(sound_t sound)
{
    switch (sound) {
    case SOUND_OVERSPEED:   return OVERSPEED;
    case SOUND_CAMERA:      return CAMERA;
    case SOUND_CAMERA_NEAR: return CAMERA_NEAR;
    case SOUND_HAZARD:      return HAZARD;
    default:                return NULL;
    }
}

static float amplitude(void)
{
    switch (volume) {
    case SPEAKER_LOW:  return 5000.0f;
    case SPEAKER_MID:  return 13000.0f;
    case SPEAKER_HIGH: return 30000.0f;
    default:           return 0.0f;
    }
}

static esp_err_t codec_write(uint8_t reg, uint8_t value)
{
    const uint8_t data[] = {reg, value};
    return i2c_master_transmit(codec, data, sizeof(data), 50);
}

/* Nạp lại codec ở đầu mỗi lần phát, khi MCLK đã chạy: giữa hai lần phát kênh
   I2S bị xoá nên codec mất clock. Cả bộ thanh ghi chỉ tốn vài ms. */
static esp_err_t codec_init(void)
{
    ESP_RETURN_ON_ERROR(codec_write(0x00, 0x1F), TAG, "reset");
    vTaskDelay(pdMS_TO_TICKS(5));
    static const uint8_t regs[][2] = {
        {0x00, 0x00}, {0x00, 0x80}, /* nhả reset, slave, bật máy trạng thái */
        {0x01, 0x3F},               /* mọi clock, MCLK lấy từ chân MCLK */
        {0x02, 0x00}, {0x03, 0x10}, {0x04, 0x10}, {0x05, 0x00},
        {0x06, 0x03}, {0x07, 0x00}, {0x08, 0xFF},
        {0x09, 0x0C}, {0x0A, 0x0C}, /* I2S 16 bit */
        {0x0D, 0x01}, {0x0E, 0x02}, {0x12, 0x00}, {0x13, 0x10}, /* nguồn analog, DAC, ngõ ra */
        {0x1C, 0x6A}, {0x37, 0x08}, /* bỏ qua equalizer */
        {0x32, 0xBF},               /* 0 dB; to nhỏ chỉnh bằng biên độ mẫu */
    };
    for (size_t i = 0; i < sizeof(regs) / sizeof(regs[0]); ++i)
        ESP_RETURN_ON_ERROR(codec_write(regs[i][0], regs[i][1]), TAG, "reg 0x%02x", regs[i][0]);
    return ESP_OK;
}

static esp_err_t channel_open(i2s_chan_handle_t *out)
{
    i2s_chan_config_t chan_cfg = I2S_CHANNEL_DEFAULT_CONFIG(I2S_NUM_0, I2S_ROLE_MASTER);
    chan_cfg.dma_desc_num = DMA_BUFFERS;
    chan_cfg.dma_frame_num = FRAMES;
    chan_cfg.auto_clear_after_cb = true;
    ESP_RETURN_ON_ERROR(i2s_new_channel(&chan_cfg, out, NULL), TAG, "tạo kênh I2S");

    i2s_std_config_t cfg = {
        .clk_cfg = I2S_STD_CLK_DEFAULT_CONFIG(SAMPLE_RATE), /* MCLK = 256 × fs */
        .slot_cfg = I2S_STD_PHILIPS_SLOT_DEFAULT_CONFIG(I2S_DATA_BIT_WIDTH_16BIT,
                                                        I2S_SLOT_MODE_STEREO),
        .gpio_cfg = {
            .mclk = PIN_MCLK, .bclk = PIN_BCLK, .ws = PIN_WS,
            .dout = PIN_DOUT, .din = I2S_GPIO_UNUSED,
        },
    };
    esp_err_t err = i2s_channel_init_std_mode(*out, &cfg);
    if (err == ESP_OK) err = i2s_channel_enable(*out);
    if (err != ESP_OK) i2s_del_channel(*out);
    return err;
}

static bool write_note(i2s_chan_handle_t channel, int hz, int ms, float amp)
{
    int16_t block[FRAMES * 2];
    int total = SAMPLE_RATE / 1000 * ms;
    float step = 2.0f * (float)M_PI * (float)hz / SAMPLE_RATE, phase = 0;
    for (int done = 0; done < total;) {
        int n = total - done < FRAMES ? total - done : FRAMES;
        for (int i = 0; i < n; ++i) {
            int edge = done + i < total - 1 - done - i ? done + i : total - 1 - done - i;
            float gain = edge < FADE_FRAMES ? (float)edge / FADE_FRAMES : 1.0f;
            int16_t sample = hz ? (int16_t)(sinf(phase) * amp * gain) : 0;
            phase += step;
            if (phase > 2.0f * (float)M_PI) phase -= 2.0f * (float)M_PI;
            block[2 * i] = block[2 * i + 1] = sample;
        }
        size_t written;
        if (i2s_channel_write(channel, block, n * 2 * sizeof(int16_t), &written,
                              WRITE_TIMEOUT_MS) != ESP_OK)
            return false;
        done += n;
    }
    return true;
}

static void play(const note_t *note)
{
    float amp = amplitude();
    if (!note || amp <= 0) return;
    i2s_chan_handle_t channel;
    if (channel_open(&channel) != ESP_OK) return;

    /* Cho codec khoá clock trước khi mở khuếch đại, tránh tiếng "bụp". */
    bool ok = codec_init() == ESP_OK && write_note(channel, 0, 40, 0);
    if (ok) gpio_set_level(PIN_AMP, 0);
    for (; ok && note->ms; ++note) ok = write_note(channel, note->hz, note->ms, amp);
    /* Đẩy lặng qua hết bộ đệm DMA để nốt cuối không bị cắt. */
    if (ok) write_note(channel, 0, 10 * (DMA_BUFFERS + 1), 0);
    gpio_set_level(PIN_AMP, 1);

    i2s_channel_disable(channel);
    i2s_del_channel(channel);
}

static void speaker_task(void *arg)
{
    (void)arg;
    sound_t sound;
    for (;;)
        if (xQueueReceive(queue, &sound, portMAX_DELAY) == pdTRUE) play(notes_for(sound));
}

bool speaker_supported(void) { return true; }

void speaker_init(void)
{
    gpio_config_t amp = {.pin_bit_mask = 1ULL << PIN_AMP, .mode = GPIO_MODE_OUTPUT};
    gpio_set_level(PIN_AMP, 1);
    gpio_config(&amp);

    i2c_master_bus_handle_t bus;
    i2c_device_config_t dev = {
        .dev_addr_length = I2C_ADDR_BIT_LEN_7,
        .device_address = CODEC_ADDR,
        .scl_speed_hz = 400000,
    };
    esp_err_t err = i2c_master_get_bus_handle(I2C_NUM_0, &bus);
    if (err == ESP_OK) err = i2c_master_probe(bus, CODEC_ADDR, 50);
    if (err == ESP_OK) err = i2c_master_bus_add_device(bus, &dev, &codec);
    if (err != ESP_OK) {
        ESP_LOGE(TAG, "ES8311 lỗi (%s) — không có tiếng", esp_err_to_name(err));
        return;
    }
    QueueHandle_t created = xQueueCreate(1, sizeof(sound_t));
    if (!created) return;
    queue = created;
    if (xTaskCreate(speaker_task, "speaker", 4096, NULL, 3, NULL) != pdPASS) {
        queue = NULL;
        vQueueDelete(created);
        ESP_LOGE(TAG, "không đủ RAM cho task loa");
        return;
    }
    ESP_LOGI(TAG, "ES8311 sẵn sàng");
}

void speaker_set_volume(speaker_volume_t value) { volume = value; }

void speaker_play(sound_t sound)
{
    if (queue && sound != SOUND_NONE) xQueueSend(queue, &sound, 0);
}
