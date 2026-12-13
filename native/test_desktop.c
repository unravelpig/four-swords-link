/* Desktop determinism harness.
 * usage: test_desktop rom.gba players viewer frames seed mode statefile out.ppm
 *   mode "host": boot, reset, save start state to statefile, then play.
 *   mode "peer": boot, load start state from statefile, then play.
 * Prints "crc <frame> <crc>" every 300 frames; peers with the same inputs must
 * print the same lines whatever their viewer is. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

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

static uint16_t scriptKeys(uint32_t seed, int player, int frame) {
	/* Hold a pseudo-random key combo for 20 frames at a time. */
	uint32_t x = seed * 2654435761u ^ (uint32_t) player * 40503u ^ (uint32_t) (frame / 20) * 69069u;
	x ^= x >> 13; x *= 0x5bd1e995u; x ^= x >> 15;
	return (uint16_t) (x & 0x3FF & ~(1u << 3)); /* never hold Start */
}

int main(int argc, char** argv) {
	if (argc < 9) {
		fprintf(stderr, "usage: %s rom players viewer frames seed host|peer statefile out.ppm\n", argv[0]);
		return 2;
	}
	size_t romSize;
	uint8_t* rom = readFile(argv[1], &romSize);
	int players = atoi(argv[2]), viewer = atoi(argv[3]), frames = atoi(argv[4]);
	uint32_t seed = (uint32_t) strtoul(argv[5], NULL, 10);
	bool host = !strcmp(argv[6], "host");
	if (!rom) { fprintf(stderr, "cannot read rom\n"); return 1; }

	fs_set_viewer(viewer, false);
	if (!fs_load(rom, romSize, players, false)) {
		fprintf(stderr, "load failed: %s\n", fs_last_log());
		return 1;
	}
	size_t ss = fs_state_size();
	uint8_t* state = malloc(ss);
	if (host) {
		fs_reset();
		fs_state_save(state, ss);
		FILE* f = fopen(argv[7], "wb");
		fwrite(state, 1, ss, f);
		fclose(f);
	} else {
		size_t n;
		uint8_t* in = readFile(argv[7], &n);
		if (!in || n != ss || !fs_state_load(in, n)) {
			fprintf(stderr, "state load failed (%zu vs %zu)\n", n, ss);
			return 1;
		}
		free(in);
	}
	if (getenv("DUMP")) { uint8_t* d = malloc(ss); fs_state_save(d, ss); FILE* f = fopen(getenv("DUMP"), "wb"); fwrite(d, 1, ss, f); fclose(f); free(d); }
	printf("statesize %zu crc0 %08x\n", ss, fs_state_crc());

	struct timespec t0, t1;
	clock_gettime(CLOCK_MONOTONIC, &t0);
	size_t audioTotal = 0;
	for (int f = 0; f < frames; ++f) {
		uint16_t keys[FS_MAX_PLAYERS] = {0};
		for (int p = 0; p < players; ++p) keys[p] = scriptKeys(seed, p, f);
		fs_run_frame(keys);
		size_t af;
		fs_audio(&af, NULL);
		audioTotal += af;
		if ((f + 1) % 300 == 0) printf("crc %d %08x\n", f + 1, fs_state_crc());
	}
	clock_gettime(CLOCK_MONOTONIC, &t1);
	double ms = (t1.tv_sec - t0.tv_sec) * 1e3 + (t1.tv_nsec - t0.tv_nsec) / 1e6;
	double rate;
	fs_audio(NULL, &rate);
	fprintf(stderr, "%d frames in %.1f ms (%.3f ms/frame), audio %zu frames @ %.0f Hz\n", frames, ms, ms / frames, audioTotal, rate);

	unsigned w, h;
	size_t pitch;
	const uint16_t* px = fs_video(&w, &h, &pitch);
	FILE* o = fopen(argv[8], "wb");
	fprintf(o, "P6\n%u %u\n255\n", w, h);
	for (unsigned i = 0; i < w * h; ++i) {
		uint16_t c = px[i];
		unsigned char rgb[3] = { (unsigned char) (((c >> 11) & 31) << 3), (unsigned char) (((c >> 5) & 63) << 2), (unsigned char) ((c & 31) << 3) };
		fwrite(rgb, 1, 3, o);
	}
	fclose(o);
	fprintf(stderr, "video %ux%u\n", w, h);
	fs_unload();
	return 0;
}
