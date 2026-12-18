// SPDX-License-Identifier: GPL-3.0-or-later
//
// Stand-in for libwebp.so inside youtubedl-android's libffmpeg.zip.so (see docs/SPEC.md §5A, "16 KB
// page size"). The upstream libwebp there is 4 KB aligned, so on 16 KB-page devices the linker
// crashes while FFmpeg starts. libavcodec needs libwebp only for its WebP *encoders*, which Ufuq
// never uses (WebP thumbnails are decoded by FFmpeg's own decoder), so every function here fails
// cleanly: FFmpeg then reports "encoder init failed" instead of crashing.
//
// Exports exactly the libwebp functions libavcodec imports. If a youtubedl-android update imports
// more, FFmpeg fails to start with "cannot locate symbol"; the build's dependency guard and the
// 16 KB emulator test catch it.

#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>

// Same layout as WebPMemoryWriter in libwebp's encode.h.
typedef struct {
    uint8_t *mem;
    size_t size;
    size_t max_size;
    uint32_t pad[1];
} WebPMemoryWriter;

int WebPConfigInitInternal(void *config, int preset, float quality, int version) {
    (void) config; (void) preset; (void) quality; (void) version;
    return 0;
}

int WebPValidateConfig(const void *config) {
    (void) config;
    return 0;
}

int WebPPictureInitInternal(void *picture, int version) {
    (void) picture; (void) version;
    return 0;
}

void WebPPictureFree(void *picture) {
    (void) picture;
}

void WebPCleanupTransparentArea(void *picture) {
    (void) picture;
}

int WebPEncode(const void *config, void *picture) {
    (void) config; (void) picture;
    return 0;
}

void WebPFree(void *ptr) {
    free(ptr);
}

void WebPMemoryWriterInit(WebPMemoryWriter *writer) {
    if (writer != NULL) {
        writer->mem = NULL;
        writer->size = 0;
        writer->max_size = 0;
    }
}

int WebPMemoryWrite(const uint8_t *data, size_t data_size, const void *picture) {
    (void) data; (void) data_size; (void) picture;
    return 0;
}

void WebPMemoryWriterClear(WebPMemoryWriter *writer) {
    if (writer != NULL) {
        free(writer->mem);
        WebPMemoryWriterInit(writer);
    }
}
