// SPDX-License-Identifier: GPL-3.0-or-later
//
// Stand-in for libwebpmux.so inside libffmpeg.zip.so; see webp.c for why. Exports exactly the
// animated-WebP encoder functions libavcodec imports, and every one fails cleanly.

#include <stddef.h>

int WebPAnimEncoderOptionsInitInternal(void *options, int version) {
    (void) options; (void) version;
    return 0;
}

void *WebPAnimEncoderNewInternal(int width, int height, const void *options, int version) {
    (void) width; (void) height; (void) options; (void) version;
    return NULL;
}

int WebPAnimEncoderAdd(void *encoder, void *frame, int timestamp_ms, const void *config) {
    (void) encoder; (void) frame; (void) timestamp_ms; (void) config;
    return 0;
}

int WebPAnimEncoderAssemble(void *encoder, void *webp_data) {
    (void) encoder; (void) webp_data;
    return 0;
}

void WebPAnimEncoderDelete(void *encoder) {
    (void) encoder;
}
