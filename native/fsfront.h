/* Minimal libretro frontend around the mgba_splitscreen core.
 * One process = one session of 2-4 linked GBAs running the same ROM.
 * Everything that affects emulation (ROM, player count, FS assist, inputs,
 * start state) must be identical on every peer; view/audio choices are
 * per-viewer and never touch emulated state. */
#ifndef FSFRONT_H
#define FSFRONT_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/* GBA key bits (mGBA order). */
enum {
	FS_KEY_A = 1 << 0,
	FS_KEY_B = 1 << 1,
	FS_KEY_SELECT = 1 << 2,
	FS_KEY_START = 1 << 3,
	FS_KEY_RIGHT = 1 << 4,
	FS_KEY_LEFT = 1 << 5,
	FS_KEY_UP = 1 << 6,
	FS_KEY_DOWN = 1 << 7,
	FS_KEY_R = 1 << 8,
	FS_KEY_L = 1 << 9,
};

#define FS_MAX_PLAYERS 4
#define FS_SAVE_SLOT_SIZE 0x20000 /* largest GBA battery save we persist (128 KiB flash) */

/* Loads the ROM into `players` linked instances and boots them (runs one
 * frame internally so the instances exist). Returns false on failure. */
bool fs_load(const uint8_t* rom, size_t size, int players, bool fsAssist);
void fs_unload(void);
int fs_players(void);

/* Per-viewer presentation: which player's screen/audio this device shows. */
void fs_set_viewer(int player /* 0-based */, bool showAll);

/* Battery saves of each seat (raw bytes, like a .sav file). */
size_t fs_sram_size(int seat);
const uint8_t* fs_sram_data(int seat);
bool fs_sram_write(int seat, const uint8_t* data, size_t size);

/* Power-cycles all instances (keeps battery saves). */
void fs_reset(void);

size_t fs_state_size(void);
bool fs_state_save(void* out, size_t size);
bool fs_state_load(const void* in, size_t size);
uint32_t fs_state_crc(void); /* CRC32 of a full savestate: desync check */

/* Advance one emulated frame with every player's keys. */
void fs_run_frame(const uint16_t keys[FS_MAX_PLAYERS]);

/* Latest video frame (RGB565). */
const uint16_t* fs_video(unsigned* width, unsigned* height, size_t* pitchBytes);

/* Stereo int16 samples produced by the last frame, and their rate (Hz). */
const int16_t* fs_audio(size_t* frames, double* sampleRate);

/* Last log line from the core (for diagnostics). */
const char* fs_last_log(void);

uint32_t fs_crc32(const void* data, size_t size);

#endif
