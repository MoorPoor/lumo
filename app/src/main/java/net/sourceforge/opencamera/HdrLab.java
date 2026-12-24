package net.sourceforge.opencamera;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.Image;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;

import net.sourceforge.opencamera.cameracontroller.RawImage;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Date;
import java.util.List;

/** Variant A: global alignment + mean of a RAW burst. Saves "single" and "mean" JPEGs. */
class HdrLab {
    private static final String TAG = "HdrLab";

    static void process(Context context, List<RawImage> raws, Date date) {
        if( android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q )
            return;
        try {
            long start = System.currentTimeMillis();
            Image first = raws.get(0).getImage();
            int w = first.getWidth(), h = first.getHeight();
            short[] ref = read(first);
            int[] sum = new int[w*h], count = new int[w*h];
            add(sum, count, ref, w, h, 0, 0);
            for(int i=1;i<raws.size();i++) {
                short[] frame = read(raws.get(i).getImage());
                int[] o = align(ref, frame, w, h);
                Log.d(TAG, "offset " + o[0] + "," + o[1]);
                add(sum, count, frame, w, h, o[0], o[1]);
            }
            ByteBuffer merged = ByteBuffer.allocateDirect(w*h*2).order(ByteOrder.nativeOrder());
            for(int i=0;i<w*h;i++)
                merged.putShort(i*2, (short)((sum[i] + count[i]/2) / count[i]));
            byte[] single = dng(raws.get(0), w, h, first.getPlanes()[0].getBuffer(), ref);
            byte[] mean = dng(raws.get(0), w, h, merged, null);
            Log.d(TAG, "merge ms: " + (System.currentTimeMillis() - start));
            Context app = context.getApplicationContext();
            new Thread(() -> {
                save(app, single, "LAB_" + date.getTime() + "_single.jpg");
                save(app, mean, "LAB_" + date.getTime() + "_A_mean.jpg");
            }).start();
        }
        catch(Exception | OutOfMemoryError e) {
            Log.e(TAG, "failed", e);
        }
    }

    /** Copies the RAW16 plane, removing row padding. */
    private static short[] read(Image image) {
        int w = image.getWidth(), h = image.getHeight();
        Image.Plane plane = image.getPlanes()[0];
        ShortBuffer b = plane.getBuffer().duplicate().order(ByteOrder.nativeOrder()).asShortBuffer();
        short[] out = new short[w*h];
        for(int y=0;y<h;y++) {
            b.position(y * plane.getRowStride()/2);
            b.get(out, y*w, w);
        }
        return out;
    }

    /** Even offsets only, so the Bayer pattern stays intact. Coarse search, then refine. */
    private static int[] align(short[] a, short[] b, int w, int h) {
        int[] best = {0, 0};
        for(int step : new int[]{8, 2}) {
            int cx = best[0], cy = best[1], range = step == 8 ? 64 : 6;
            long min = Long.MAX_VALUE;
            for(int dy=cy-range;dy<=cy+range;dy+=step) {
                for(int dx=cx-range;dx<=cx+range;dx+=step) {
                    long sad = 0;
                    for(int y=80;y<h-80;y+=32)
                        for(int x=80;x<w-80;x+=32)
                            sad += Math.abs((a[y*w+x] & 0xffff) - (b[(y+dy)*w+x+dx] & 0xffff));
                    if( sad < min ) {
                        min = sad;
                        best = new int[]{dx, dy};
                    }
                }
            }
        }
        return best;
    }

    private static void add(int[] sum, int[] count, short[] f, int w, int h, int dx, int dy) {
        for(int y=Math.max(0, -dy);y<Math.min(h, h-dy);y++) {
            for(int x=Math.max(0, -dx);x<Math.min(w, w-dx);x++) {
                sum[y*w+x] += f[(y+dy)*w+x+dx] & 0xffff;
                count[y*w+x]++;
            }
        }
    }

    /** Wraps RAW data as in-memory DNG, so Android does demosaicing and colour. */
    private static byte[] dng(RawImage meta, int w, int h, ByteBuffer data, short[] packed) throws java.io.IOException {
        if( packed != null ) {
            data = ByteBuffer.allocateDirect(w*h*2).order(ByteOrder.nativeOrder());
            data.asShortBuffer().put(packed);
        }
        data.rewind();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        meta.getDngCreator().writeByteBuffer(out, new Size(w, h), data, 0);
        return out.toByteArray();
    }

    private static void save(Context context, byte[] dng, String name) {
        try {
            Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(dng)), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setMutableRequired(true);
            });
            brighten(bitmap);
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/LumoLab");
            ContentResolver resolver = context.getContentResolver();
            Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            try(OutputStream out = resolver.openOutputStream(uri)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out);
            }
            bitmap.recycle();
        }
        catch(Exception | OutOfMemoryError e) {
            Log.e(TAG, "save failed: " + name, e);
        }
    }

    /** Simple auto exposure: lift the 99th percentile towards white, with a soft shoulder. */
    private static void brighten(Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int[] hist = new int[256], row = new int[w];
        for(int y=0;y<h;y+=8) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            for(int c : row)
                hist[Math.max((c>>16)&255, Math.max((c>>8)&255, c&255))]++;
        }
        long total = 0, seen = 0;
        for(int n : hist) total += n;
        int white = 0;
        while( white < 255 && (seen += hist[white]) < total*0.99 ) white++;
        float gain = Math.max(1.0f, Math.min(3.0f, 245.0f / Math.max(1, white)));
        int[] lut = new int[256];
        for(int i=0;i<256;i++) {
            float v = i/255.0f * gain;
            lut[i] = Math.round(255 * v * (1 + v/(gain*gain)) / (1 + v));
        }
        for(int y=0;y<h;y++) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            for(int x=0;x<w;x++) {
                int c = row[x];
                row[x] = 0xff000000 | (lut[(c>>16)&255]<<16) | (lut[(c>>8)&255]<<8) | lut[c&255];
            }
            bitmap.setPixels(row, 0, w, 0, y, w, 1);
        }
    }
}
