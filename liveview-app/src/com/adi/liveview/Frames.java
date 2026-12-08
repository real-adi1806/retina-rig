package com.adi.liveview;

/**
 * Turns a YUV 4:2:0 frame (any row and pixel strides) into luma and green planes in 0..1,
 * averaged over bin x bin blocks. Plain Java, so the Mac test feeds it exactly as the camera does.
 */
final class Frames {
    private Frames() {}

    static void yuvToLumaGreen(byte[] y, int yRow, byte[] u, byte[] v, int uvRow, int uvPix,
                               int srcW, int srcH, int bin, float[] lum, float[] green) {
        final int ow = srcW / bin, oh = srcH / bin;
        final float inv = 1f / (bin * bin * 255f);
        for (int oy = 0; oy < oh; oy++) {
            final int sy = oy * bin;
            for (int ox = 0; ox < ow; ox++) {
                final int sx = ox * bin;
                int sum = 0;
                for (int j = 0; j < bin; j++) {
                    final int row = (sy + j) * yRow + sx;
                    for (int i = 0; i < bin; i++) sum += y[row + i] & 0xff;
                }
                final float yy = sum * inv;
                // Chroma is half resolution: take the sample nearest the block centre.
                final int ci = ((sy + bin / 2) >> 1) * uvRow + ((sx + bin / 2) >> 1) * uvPix;
                final float cu = ((u[ci] & 0xff) - 128) / 255f;
                final float cv = ((v[ci] & 0xff) - 128) / 255f;
                final float g = yy - 0.344136f * cu - 0.714136f * cv; // full-range BT.601, as camera YUV is
                final int o = oy * ow + ox;
                lum[o] = yy;
                green[o] = g < 0 ? 0 : g > 1 ? 1 : g;
            }
        }
    }
}
