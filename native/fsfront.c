#include "fsfront.h"

#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "libretro.h"

/* mGBA prints every log line to stdout when no logger is installed (megabytes
 * per second with the link debug output): install a silent one. */
struct mLogger {
	void (*log)(struct mLogger*, int category, int level, const char* format, va_list args);
	void* filter;
};
void mLogSetDefaultLogger(struct mLogger*);
static void quietLog(struct mLogger* l, int category, int level, const char* format, va_list args) {
	(void) l; (void) category; (void) level; (void) format; (void) args;
}
static struct mLogger g_quietLogger = { quietLog, NULL };

/* Same values the core declares for its subsystems. */
#define FS_GAME_TYPE_LINK_2P 0x201
#define FS_GAME_TYPE_LINK_3P 0x202
#define FS_GAME_TYPE_LINK_4P 0x203
#define FS_MEMORY_P2 0x100

static int g_players;
static bool g_fsAssist;
static int g_viewer;
static bool g_showAll;
static bool g_optionsDirty = true;
static uint16_t g_keys[FS_MAX_PLAYERS];
static uint8_t* g_rom;
static size_t g_romSize;

static const uint16_t* g_video;
static unsigned g_videoW, g_videoH;
static size_t g_videoPitch;
static uint16_t* g_videoCopy;
static size_t g_videoCopySize;

#define FS_AUDIO_MAX 8192
static int16_t g_audio[FS_AUDIO_MAX * 2];
static size_t g_audioFrames;
static double g_sampleRate = 32768.0;

static char g_lastLog[256];
static char g_optFocus[4] = "1";
static char g_optAudio[16] = "player 1";
static char g_optPlayers[4] = "4";

static const unsigned kRetroIdToBit[16] = {
	/* RETRO_DEVICE_ID_JOYPAD_B .. R3 */
	[RETRO_DEVICE_ID_JOYPAD_B] = FS_KEY_B,
	[RETRO_DEVICE_ID_JOYPAD_Y] = 0,
	[RETRO_DEVICE_ID_JOYPAD_SELECT] = FS_KEY_SELECT,
	[RETRO_DEVICE_ID_JOYPAD_START] = FS_KEY_START,
	[RETRO_DEVICE_ID_JOYPAD_UP] = FS_KEY_UP,
	[RETRO_DEVICE_ID_JOYPAD_DOWN] = FS_KEY_DOWN,
	[RETRO_DEVICE_ID_JOYPAD_LEFT] = FS_KEY_LEFT,
	[RETRO_DEVICE_ID_JOYPAD_RIGHT] = FS_KEY_RIGHT,
	[RETRO_DEVICE_ID_JOYPAD_A] = FS_KEY_A,
	[RETRO_DEVICE_ID_JOYPAD_X] = 0,
	[RETRO_DEVICE_ID_JOYPAD_L] = FS_KEY_L,
	[RETRO_DEVICE_ID_JOYPAD_R] = FS_KEY_R,
};

static void fs_log(enum retro_log_level level, const char* fmt, ...) {
	(void) level;
	va_list ap;
	va_start(ap, fmt);
	vsnprintf(g_lastLog, sizeof(g_lastLog), fmt, ap);
	va_end(ap);
}

const char* fs_last_log(void) {
	return g_lastLog;
}

static bool environment(unsigned cmd, void* data) {
	switch (cmd) {
	case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
		((struct retro_log_callback*) data)->log = fs_log;
		return true;
	case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
		return *(enum retro_pixel_format*) data == RETRO_PIXEL_FORMAT_RGB565;
	case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
		*(unsigned*) data = 0; /* core falls back to SET_VARIABLES; we answer GET_VARIABLE */
		return true;
	case RETRO_ENVIRONMENT_GET_VARIABLE: {
		struct retro_variable* var = data;
		const char* v = NULL;
		if (!strcmp(var->key, "splitscreen_layout")) {
			v = g_showAll ? "auto" : "focus";
		} else if (!strcmp(var->key, "splitscreen_focus_player")) {
			v = g_optFocus;
		} else if (!strcmp(var->key, "splitscreen_audio")) {
			v = g_optAudio;
		} else if (!strcmp(var->key, "splitscreen_players")) {
			v = g_optPlayers;
		} else if (!strcmp(var->key, "splitscreen_fs_assist")) {
			v = g_fsAssist ? "on" : "off";
		} else if (!strcmp(var->key, "splitscreen_overlays")) {
			v = g_showAll ? "on" : "off";
		} else if (!strcmp(var->key, "splitscreen_audio_low_pass")) {
			v = "on";
		} else if (!strcmp(var->key, "splitscreen_audio_limiter")) {
			v = "on";
		}
		var->value = v;
		return v != NULL;
	}
	case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
		*(bool*) data = g_optionsDirty;
		g_optionsDirty = false;
		return true;
	case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: {
		const struct retro_system_av_info* info = data;
		if (info->timing.sample_rate > 0) {
			g_sampleRate = info->timing.sample_rate;
		}
		return true;
	}
	case RETRO_ENVIRONMENT_SET_GEOMETRY:
	case RETRO_ENVIRONMENT_SET_VARIABLES:
	case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
	case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
	case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
	case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
		return true;
	default:
		return false;
	}
}

static void video_refresh(const void* data, unsigned width, unsigned height, size_t pitch) {
	if (!data) {
		return; /* dupe frame: keep previous */
	}
	size_t need = (size_t) width * height;
	if (need > g_videoCopySize) {
		free(g_videoCopy);
		g_videoCopy = malloc(need * sizeof(uint16_t));
		g_videoCopySize = need;
	}
	for (unsigned y = 0; y < height; ++y) {
		memcpy(g_videoCopy + (size_t) y * width, (const uint8_t*) data + y * pitch, width * sizeof(uint16_t));
	}
	g_video = g_videoCopy;
	g_videoW = width;
	g_videoH = height;
	g_videoPitch = width * sizeof(uint16_t);
}

static void audio_sample(int16_t left, int16_t right) {
	if (g_audioFrames < FS_AUDIO_MAX) {
		g_audio[g_audioFrames * 2] = left;
		g_audio[g_audioFrames * 2 + 1] = right;
		++g_audioFrames;
	}
}

static size_t audio_batch(const int16_t* data, size_t frames) {
	size_t room = FS_AUDIO_MAX - g_audioFrames;
	size_t n = frames < room ? frames : room;
	memcpy(g_audio + g_audioFrames * 2, data, n * 2 * sizeof(int16_t));
	g_audioFrames += n;
	return frames;
}

static void input_poll(void) {
}

static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
	(void) index;
	if (port >= FS_MAX_PLAYERS || device != RETRO_DEVICE_JOYPAD) {
		return 0;
	}
	if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
		int16_t mask = 0;
		for (unsigned i = 0; i < 16; ++i) {
			if (kRetroIdToBit[i] && (g_keys[port] & kRetroIdToBit[i])) {
				mask |= 1 << i;
			}
		}
		return mask;
	}
	if (id >= 16) {
		return 0;
	}
	return (g_keys[port] & kRetroIdToBit[id]) ? 1 : 0;
}

static bool g_inited;

bool fs_load(const uint8_t* rom, size_t size, int players, bool fsAssist) {
	if (players < 2 || players > FS_MAX_PLAYERS || !rom || !size) {
		return false;
	}
	fs_unload();
	g_players = players;
	g_fsAssist = fsAssist;
	snprintf(g_optPlayers, sizeof(g_optPlayers), "%d", players);
	g_optionsDirty = true;

	retro_set_environment(environment);
	retro_set_video_refresh(video_refresh);
	retro_set_audio_sample(audio_sample);
	retro_set_audio_sample_batch(audio_batch);
	retro_set_input_poll(input_poll);
	retro_set_input_state(input_state);
	mLogSetDefaultLogger(&g_quietLogger);
	if (!g_inited) {
		retro_init();
		g_inited = true;
	}

	g_rom = malloc(size);
	if (!g_rom) {
		return false;
	}
	memcpy(g_rom, rom, size);
	g_romSize = size;

	struct retro_game_info info[FS_MAX_PLAYERS];
	for (int i = 0; i < players; ++i) {
		info[i].path = NULL;
		info[i].data = g_rom;
		info[i].size = g_romSize;
		info[i].meta = NULL;
	}
	unsigned type = players == 2 ? FS_GAME_TYPE_LINK_2P : players == 3 ? FS_GAME_TYPE_LINK_3P : FS_GAME_TYPE_LINK_4P;
	if (!retro_load_game_special(type, info, players)) {
		free(g_rom);
		g_rom = NULL;
		return false;
	}
	/* The core builds its instances lazily on the first retro_run. */
	memset(g_keys, 0, sizeof(g_keys));
	g_audioFrames = 0;
	retro_run();
	if (!retro_get_memory_data(RETRO_MEMORY_SAVE_RAM)) {
		return false;
	}
	return true;
}

void fs_unload(void) {
	if (g_rom) {
		retro_unload_game();
		free(g_rom);
		g_rom = NULL;
		g_romSize = 0;
	}
	g_players = 0;
	g_video = NULL;
}

int fs_players(void) {
	return g_players;
}

void fs_set_viewer(int player, bool showAll) {
	if (player < 0 || player >= FS_MAX_PLAYERS) {
		player = 0;
	}
	g_viewer = player;
	g_showAll = showAll;
	snprintf(g_optFocus, sizeof(g_optFocus), "%d", player + 1);
	snprintf(g_optAudio, sizeof(g_optAudio), "player %d", player + 1);
	g_optionsDirty = true;
}

static unsigned seat_memory_id(int seat) {
	return seat == 0 ? RETRO_MEMORY_SAVE_RAM : (unsigned) (FS_MEMORY_P2 + seat - 1);
}

size_t fs_sram_size(int seat) {
	if (seat < 0 || seat >= g_players) {
		return 0;
	}
	return retro_get_memory_size(seat_memory_id(seat));
}

const uint8_t* fs_sram_data(int seat) {
	if (seat < 0 || seat >= g_players) {
		return NULL;
	}
	return retro_get_memory_data(seat_memory_id(seat));
}

bool fs_sram_write(int seat, const uint8_t* data, size_t size) {
	uint8_t* mem = (uint8_t*) fs_sram_data(seat);
	size_t cap = fs_sram_size(seat);
	if (!mem || !cap || !data) {
		return false;
	}
	if (size > cap) {
		size = cap;
	}
	memcpy(mem, data, size);
	return true;
}

void fs_reset(void) {
	retro_reset();
}

size_t fs_state_size(void) {
	return retro_serialize_size();
}

bool fs_state_save(void* out, size_t size) {
	return retro_serialize(out, size);
}

bool fs_state_load(const void* in, size_t size) {
	return retro_unserialize(in, size);
}

static uint32_t crcTable[256];

uint32_t fs_crc32(const void* data, size_t size) {
	if (!crcTable[1]) {
		for (uint32_t i = 0; i < 256; ++i) {
			uint32_t c = i;
			for (int k = 0; k < 8; ++k) {
				c = (c & 1) ? 0xEDB88320u ^ (c >> 1) : c >> 1;
			}
			crcTable[i] = c;
		}
	}
	uint32_t crc = 0xFFFFFFFFu;
	const uint8_t* p = data;
	for (size_t i = 0; i < size; ++i) {
		crc = crcTable[(crc ^ p[i]) & 0xFF] ^ (crc >> 8);
	}
	return crc ^ 0xFFFFFFFFu;
}

uint32_t fs_state_crc(void) {
	size_t size = fs_state_size();
	if (!size) {
		return 0;
	}
	void* buf = malloc(size);
	if (!buf) {
		return 0;
	}
	uint32_t crc = 0;
	if (fs_state_save(buf, size)) {
		crc = fs_crc32(buf, size);
	}
	free(buf);
	return crc;
}

void fs_run_frame(const uint16_t keys[FS_MAX_PLAYERS]) {
	for (int i = 0; i < FS_MAX_PLAYERS; ++i) {
		g_keys[i] = i < g_players ? keys[i] : 0;
	}
	g_audioFrames = 0;
	retro_run();
}

const uint16_t* fs_video(unsigned* width, unsigned* height, size_t* pitchBytes) {
	if (width) *width = g_videoW;
	if (height) *height = g_videoH;
	if (pitchBytes) *pitchBytes = g_videoPitch;
	return g_video;
}

const int16_t* fs_audio(size_t* frames, double* sampleRate) {
	if (frames) *frames = g_audioFrames;
	if (sampleRate) *sampleRate = g_sampleRate;
	return g_audio;
}
