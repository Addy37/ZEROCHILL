package com.webapp.crazyshit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import androidx.core.graphics.PathParser;

/** Local one-shot icon choreography. No navigation, layout or resource changes at rest. */
final class NavbarIconMotion {
    static final int SHOWS = 0, SHITTOK = 1, ONLYFAP = 2, LIBRARY = 3;
    static int duration(int index) { return index == ONLYFAP ? 1050 : index == SHOWS ? 440 : 420; }
    private static final float[][] REST = {
        {10.9f, 2.06f},
        {11.13f, 2.43f},
        {10.9f, 4.3f},
        {11.13f, 4.36f},
        {11.5f, 3.86f},
        {11.77f, 2.99f},
        {12.05f, 3.12f},
        {12.05f, 3.68f},
        {11.72f, 4.67f},
        {11.22f, 5.48f},
        {11.27f, 6.22f},
        {11.68f, 6.78f},
        {11.36f, 8.58f},
        {11.18f, 8.83f},
        {10.3f, 8.89f},
        {10.17f, 9.33f},
        {10.76f, 10.14f},
        {11.91f, 11.01f},
        {12.55f, 11.75f},
        {12.64f, 12.56f},
        {12.37f, 13.24f},
        {13.24f, 13.18f},
        {13.56f, 12.5f},
        {14.06f, 12.43f},
        {14.2f, 12.19f},
        {14.61f, 9.64f},
        {13.97f, 8.89f},
        {13.88f, 7.65f},
        {14.57f, 5.17f},
        {14.84f, 5.6f},
        {14.8f, 6.53f},
        {14.43f, 7.78f},
        {14.43f, 8.4f},
        {14.61f, 8.65f},
        {14.84f, 8.65f},
        {15.16f, 7.78f},
        {15.35f, 5.98f},
        {15.9f, 5.29f},
        {16.12f, 5.35f},
        {16.22f, 6.6f},
        {15.8f, 6.84f},
        {15.57f, 7.96f},
        {15.57f, 8.77f},
        {15.85f, 9.14f},
        {16.22f, 8.71f},
        {16.72f, 6.04f},
        {17.13f, 5.79f},
        {17.13f, 6.97f},
        {16.9f, 7.28f},
        {16.68f, 9.08f},
        {16.26f, 9.7f},
        {15.39f, 9.89f},
        {14.89f, 12.19f},
        {15.21f, 13.18f},
        {14.25f, 14.98f},
        {16.4f, 13.99f},
        {17.27f, 14.17f},
        {18.55f, 15.73f},
        {20.94f, 19.33f},
        {22.95f, 21.57f},
        {22.82f, 21.94f},
        {21.76f, 21.81f},
        {20.66f, 20.94f},
        {19.98f, 20.88f},
        {19.84f, 19.89f},
        {19.56f, 19.45f},
        {17.36f, 17.9f},
        {16.31f, 16.35f},
        {15.39f, 17.03f},
        {12.23f, 20.45f},
        {10.76f, 21.25f},
        {9.66f, 21.25f},
        {8.84f, 20.94f},
        {7.97f, 19.76f},
        {7.05f, 19.2f},
        {6.91f, 20.7f},
        {6.32f, 21.38f},
        {5.17f, 21.94f},
        {5.12f, 21.44f},
        {5.63f, 21.01f},
        {5.77f, 20.63f},
        {5.22f, 20.63f},
        {4.21f, 21.32f},
        {3.66f, 21.38f},
        {3.7f, 20.82f},
        {4.39f, 20.14f},
        {5.17f, 19.7f},
        {6.13f, 19.58f},
        {6.18f, 18.21f},
        {5.86f, 17.09f},
        {5.12f, 16.22f},
        {4.35f, 15.85f},
        {3.48f, 15.85f},
        {2.83f, 16.16f},
        {2.33f, 16.78f},
        {3.57f, 16.66f},
        {3.57f, 16.84f},
        {2.7f, 17.22f},
        {1.37f, 18.46f},
        {1.18f, 18.4f},
        {1.32f, 16.53f},
        {2.01f, 15.29f},
        {2.19f, 15.29f},
        {2.19f, 15.54f},
        {1.92f, 16.04f},
        {3.25f, 15.23f},
        {4.39f, 15.11f},
        {5.22f, 15.42f},
        {6.32f, 16.22f},
        {7.1f, 12.62f},
        {7f, 11.75f},
        {5.95f, 12.68f},
        {4.25f, 13.12f},
        {3.66f, 12.87f},
        {3.66f, 12.68f},
        {4.48f, 12.31f},
        {4.94f, 11.69f},
        {3.66f, 12.12f},
        {2.47f, 12.06f},
        {1.69f, 11.69f},
        {1.23f, 11.19f},
        {1.05f, 10.51f},
        {1.69f, 11.01f},
        {2.7f, 11.13f},
        {3.25f, 10.94f},
        {3.93f, 10.39f},
        {3.93f, 10.26f},
        {3.02f, 10.26f},
        {2.33f, 9.89f},
        {1.87f, 9.14f},
        {1.87f, 8.77f},
        {2.7f, 9.33f},
        {3.34f, 9.33f},
        {4.44f, 8.77f},
        {4.71f, 8.34f},
        {3.38f, 8.15f},
        {2.92f, 7.78f},
        {2.97f, 7.53f},
        {3.89f, 7.53f},
        {4.58f, 7.16f},
        {6.32f, 4.92f},
        {7.51f, 3.8f},
        {8.65f, 3.37f},
        {10.35f, 3.49f},
        {10.62f, 3.12f}
    };
    private static final float[][] HAIR = {
        {5.7f, 11.28f},
        {4.15f, 11.3f},
        {3.28f, 10.62f},
        {3.28f, 10.4f},
        {4.1f, 10.45f},
        {4.86f, 10.06f},
        {3.42f, 10.12f},
        {2.25f, 9.65f},
        {1.55f, 8.9f},
        {1.18f, 8.16f},
        {1.18f, 7.52f},
        {1.84f, 8.1f},
        {2.7f, 8.55f},
        {3.38f, 8.63f},
        {4.22f, 8.38f},
        {4.4f, 8.16f},
        {3.2f, 8.02f},
        {2.35f, 7.32f},
        {2f, 6.65f},
        {2.1f, 6.25f},
        {2.9f, 6.92f},
        {3.65f, 7.06f},
        {4.7f, 6.78f},
        {5.15f, 6.47f},
        {3.88f, 5.98f},
        {3.51f, 5.47f},
        {3.68f, 5.25f},
        {4.56f, 5.59f},
        {5.26f, 5.5f},
        {6.7f, 4.19f},
        {7.51f, 3.8f},
        {8.65f, 3.37f},
        {10.35f, 3.49f},
        {10.62f, 3.12f}
    };
    private static final int FORK_START = 22, FORK_END = 53,
            LEG_START = 57, LEG_END = 68, HAIR_START = 111;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tv = path("M5.2,7.4 H18.8 C20.1,7.4 21,8.3 21,9.6 V17.8 C21,19.1 20.1,20 18.8,20 H5.2 C3.9,20 3,19.1 3,17.8 V9.6 C3,8.3 3.9,7.4 5.2,7.4 Z");
    private final Path antennas = path("M9.1,7.1 L6.8,4.5 M14.9,7.1 L17.2,4.5");
    private final Path play = path("M10.2,10.6 L16,13.7 L10.2,16.8 Z");
    private final Path phone = path("M7,2.5 H17 C18.1,2.5 19,3.4 19,4.5 V19.5 C19,20.6 18.1,21.5 17,21.5 H7 C5.9,21.5 5,20.6 5,19.5 V4.5 C5,3.4 5.9,2.5 7,2.5 Z M8.5,15.5 H15.5 M9.5,18.5 H14.5");
    private final Path arrow = path("M12,5.5 V12 M9.5,9.5 L12,12 L14.5,9.5");
    private final Path libraryBack = path("M4,6H2v14c0,1.1 0.9,2 2,2h14v-2H4V6z");
    private final Path libraryFront = path("M20,2H8c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM20,16H8V4h12v12z");
    private final Path holes = path("M8.61,13.43 L8.10,14.48 L7.42,17.40 L7.46,18.02 L7.78,18.40 L8.15,18.40 L8.47,18.09 L8.97,16.66 L9.02,14.55 Z M13.01,14.24 L12.09,14.55 L11.63,14.98 L11.63,16.97 L12.60,16.35 L13.42,15.35 L13.56,14.48 L13.47,14.30 Z");
    private final Path character = new Path();
    private final Path heart = path("M0,2 C-1,1.1 -2.4,0 -2.4,-1.3 C-2.4,-3 0,-3.1 0,-1.5 C0,-3.1 2.4,-3 2.4,-1.3 C2.4,0 1,1.1 0,2Z");
    private static Path path(String data) { return PathParser.createPathFromPathData(data); }
    static float track(float t, float... keys) {
        for (int i = 2; i < keys.length; i += 2) {
            if (t <= keys[i]) {
                float u = Math.max(0f, Math.min(1f, (t - keys[i-2]) / (keys[i] - keys[i-2])));
                u = u*u*(3f-2f*u);
                return keys[i-1] + (keys[i+1] - keys[i-1])*u;
            }
        }
        return keys[keys.length-1];
    }
    static float hair(float t) { return track(t,0,0,.10f,.12f,.27f,1,.39f,.48f,.53f,.08f,.66f,0,1,0); }
    static float leg(float t) { return track(t,0,0,.11f,0,.34f,-48,.64f,-48,.87f,4,1,0); }
    static float fork(float t) { return track(t,0,0,.34f,0,.43f,-6,.57f,37,.64f,30,.86f,0,1,0); }
    static float heartSize(float t) { return track(t,0,0,.19f,0,.34f,.95f,.52f,1,.57f,1,.58f,0,1,0); }
    void draw(Canvas c, int index, float t, int color, float width, float height) {
        c.save();
        c.translate((width-Math.min(width,height))/2f,(height-Math.min(width,height))/2f);
        float scale = Math.min(width,height)/24f;
        c.scale(scale,scale);
        paint.setColor(color);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f);
        if (index == SHOWS) {
            c.drawPath(tv,paint);
            c.save(); c.rotate(track(t,0,0,.25f,-13,.55f,11,.8f,-4,1,0),12,7.1f);
            c.drawPath(antennas,paint); c.restore();
            float s = track(t,0,1,.45f,1.28f,1,1);
            c.save(); c.scale(s,s,13,13.7f); paint.setStyle(Paint.Style.FILL); c.drawPath(play,paint); c.restore();
        } else if (index == SHITTOK) {
            paint.setStrokeWidth(2f);
            float s=track(t,0,0,.5f,1,1,0);
            c.save(); c.scale(1+.06f*s,1-.05f*s,12,12);
            c.drawPath(phone,paint);
            c.save(); c.translate(0,track(t,0,0,.18f,-3,.55f,1.5f,.8f,-.6f,1,0));
            c.drawPath(arrow,paint); c.restore(); c.restore();
        } else if (index == LIBRARY) {
            paint.setStyle(Paint.Style.FILL);
            c.drawPath(libraryBack,paint);
            c.save();
            c.translate(0,track(t,0,0,.22f,-2.2f,.55f,.9f,.8f,-.45f,1,0));
            float s = track(t,0,0,.55f,1,1,0);
            c.scale(1+.04f*s,1-.05f*s,14,10);
            c.drawPath(libraryFront,paint); c.restore();
        } else if (index == ONLYFAP) {
            paint.setStyle(Paint.Style.FILL);
            // Exact original outline at both endpoints, hand-drawn hair pose and rigid
            // leg/trident rotations around joints. All motion stays local to the artwork.
            float h=hair(t), l=leg(t), f=fork(t);
            character.rewind(); character.setFillType(Path.FillType.EVEN_ODD);
            double lr=Math.toRadians(l), fr=Math.toRadians(f);
            float lc=(float)Math.cos(lr), ls=(float)Math.sin(lr);
            float fc=(float)Math.cos(fr), fs=(float)Math.sin(fr);
            for (int i=0;i<REST.length;i++) {
                float x=REST[i][0], y=REST[i][1];
                if (i>=HAIR_START) {
                    x+=(HAIR[i-HAIR_START][0]-x)*h;
                    y+=(HAIR[i-HAIR_START][1]-y)*h;
                } else if (i>=FORK_START && i<FORK_END) {
                    float dx=x-14, dy=y-13.25f;
                    x=14+dx*fc-dy*fs; y=13.25f+dx*fs+dy*fc;
                } else if (i>=LEG_START && i<LEG_END) {
                    float dx=x-17, dy=y-15;
                    x=17+dx*lc-dy*ls; y=15+dx*ls+dy*lc;
                }
                if (i==0) character.moveTo(x,y); else character.lineTo(x,y);
            }
            character.close(); character.addPath(holes);
            // Slight inset during the action keeps the heart and particles within the icon.
            float fit = 1f-.13f*track(t,0,0,.17f,1,.82f,1,1,0);
            c.save(); c.scale(fit,fit,12,12);
            c.drawPath(character,paint);
            float hs=heartSize(t);
            float hy=track(t,0,11,.2f,11,.51f,8,.57f,8,1,8);
            if (hs>0) {
                c.save(); c.translate(22.25f,hy); c.scale(hs*.85f,hs*.85f);
                c.drawPath(heart,paint); c.restore();
            }
            if (t>=.57f && t<.8f) {
                float q=(t-.57f)/.23f, r=1+q*3.2f;
                int originalAlpha=paint.getAlpha();
                paint.setAlpha(Math.round(originalAlpha*(1-q)));
                for(int i=0;i<5;i++) {
                    double angle=Math.toRadians(-90+i*72);
                    c.drawCircle(22.25f+(float)Math.cos(angle)*r,8+(float)Math.sin(angle)*r,.48f*(1-q*.55f),paint);
                }
                paint.setAlpha(originalAlpha);
            }
            c.restore();
        }
        c.restore();
    }
}
