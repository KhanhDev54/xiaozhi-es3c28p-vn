/* Board không có loa. */
#include "speaker.h"

bool speaker_supported(void) { return false; }
void speaker_init(void) {}
void speaker_set_volume(speaker_volume_t volume) { (void)volume; }
void speaker_play(sound_t sound) { (void)sound; }
