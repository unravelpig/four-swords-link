/* Scripted multi-GBA driver for menu walkthroughs.
 * usage: script_desktop rom.gba players fsAssist script.txt outdir
 * Script lines:
 *   <frames> <keys>              same keys for every player
 *   <frames> <k0> <k1> [k2] [k3] per-player keys
 *   shot <name>                  write outdir/<name>.ppm (all screens)
 *   tap <keys> [player]          hold 6 frames, release 24 (all players or one)
 * keys: '-' or names joined with '+': A B SELECT START RIGHT LEFT UP DOWN R L */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "fsfront.h"

static uint8_t* readFile(const char* path, size_t* size) {
	FILE* f = fopen(path, "rb");
	if (!f) return NULL;
	fseek(f, 0, SEEK_END);
	long n = ftell(f);
	fseek(f, 0, SEEK_SET);
	uint8_t* buf = malloc(n);
	if (fread(buf, 1, n, f) != (size_t) n) { fclose(f); free(buf); return NULL; }
	fclose(f);
	*size = n;
	return buf;
}

static uint16_t parseKeys(const char* s) {
	static const char* names[] = { "A", "B", "SELECT", "START", "RIGHT", "LEFT", "UP", "DOWN", "R", "L" };
	if (!strcmp(s, "-")) return 0;
	uint16_t k = 0;
	char buf[128];
	snprintf(buf, sizeof(buf), "%s", s);
	for (char* t = strtok(buf, "+"); t; t = strtok(NULL, "+")) {
		int found = 0;
		for (int i = 0; i < 10; ++i) if (!strcmp(t, names[i])) { k |= 1u << i; found = 1; }
		if (!found) fprintf(stderr, "unknown key %s\n", t);
	}
	return k;
}

static int players;
static long frameNo;

static void run(int n, const uint16_t* keys) {
	for (int i = 0; i < n; ++i, ++frameNo) {
		uint16_t k[FS_MAX_PLAYERS] = {0};
		memcpy(k, keys, sizeof(uint16_t) * players);
		fs_run_frame(k);
		fs_audio(NULL, NULL);
	}
}

static void shot(const char* dir, const char* name) {
	unsigned w, h;
	size_t pitch;
	const uint16_t* px = fs_video(&w, &h, &pitch);
	char path[512];
	snprintf(path, sizeof(path), "%s/%s.ppm", dir, name);
	FILE* o = fopen(path, "wb");
	fprintf(o, "P6\n%u %u\n255\n", w, h);
	for (unsigned y = 0; y < h; ++y) {
		const uint16_t* row = (const uint16_t*) ((const uint8_t*) px + y * pitch);
		for (unsigned x = 0; x < w; ++x) {
			uint16_t c = row[x];
			unsigned char rgb[3] = { (unsigned char) (((c >> 11) & 31) << 3), (unsigned char) (((c >> 5) & 63) << 2), (unsigned char) ((c & 31) << 3) };
			fwrite(rgb, 1, 3, o);
		}
	}
	fclose(o);
	printf("shot %s frame %ld crc %08x\n", name, frameNo, fs_state_crc());
}

int main(int argc, char** argv) {
	if (argc < 6) {
		fprintf(stderr, "usage: %s rom players fsAssist script outdir\n", argv[0]);
		return 1;
	}
	size_t romSize;
	uint8_t* rom = readFile(argv[1], &romSize);
	players = atoi(argv[2]);
	if (!rom || !fs_load(rom, romSize, players, atoi(argv[3]) != 0)) {
		fprintf(stderr, "load failed: %s\n", fs_last_log());
		return 1;
	}
	fs_set_viewer(getenv("VIEWER") ? atoi(getenv("VIEWER")) : 0, !getenv("VIEWER"));
	fs_reset();
	if (getenv("LOAD")) {
		size_t n; uint8_t* st = readFile(getenv("LOAD"), &n);
		if (!st || !fs_state_load(st, n)) { fprintf(stderr, "state load failed\n"); return 1; }
		printf("loaded state crc %08x\n", fs_state_crc());
	}
	FILE* s = fopen(argv[4], "r");
	char line[256];
	while (s && fgets(line, sizeof(line), s)) {
		char* tok[6];
		int nt = 0;
		for (char* t = strtok(line, " \t\r\n"); t && nt < 6; t = strtok(NULL, " \t\r\n")) tok[nt++] = t;
		if (!nt || tok[0][0] == '#') continue;
		uint16_t keys[FS_MAX_PLAYERS] = {0};
		if (!strcmp(tok[0], "shot") && nt > 1) {
			shot(argv[5], tok[1]);
		} else if (!strcmp(tok[0], "tap") && nt > 1) {
			uint16_t k = parseKeys(tok[1]);
			if (nt > 2) keys[atoi(tok[2])] = k;
			else for (int p = 0; p < players; ++p) keys[p] = k;
			run(6, keys);
			memset(keys, 0, sizeof(keys));
			run(24, keys);
		} else {
			int n = atoi(tok[0]);
			if (nt == 2) for (int p = 0; p < players; ++p) keys[p] = parseKeys(tok[1]);
			else for (int p = 0; p < players && p + 1 < nt; ++p) keys[p] = parseKeys(tok[p + 1]);
			run(n, keys);
		}
	}
	shot(argv[5], "final");
	if (getenv("SAVE")) {
		size_t n = fs_state_size(); uint8_t* st = malloc(n);
		fs_state_save(st, n);
		FILE* o = fopen(getenv("SAVE"), "wb"); fwrite(st, 1, n, o); fclose(o);
		printf("saved state %zu bytes crc %08x\n", n, fs_state_crc());
	}
	fs_unload();
	return 0;
}
