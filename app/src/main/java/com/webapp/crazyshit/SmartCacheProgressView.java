package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Theme-aware capsule or avatar ring. Unknown work never shows a fake percentage. */
final class SmartCacheProgressView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect visible = new Rect();
    private final RectF bounds = new RectF();
    private float fraction = -1, previousFraction=-1;
    private long changeAt;
    private boolean complete;
    private boolean moving, ring;
    private boolean compactRing, blocked;
    private final Path bolt = new Path();
    SmartCacheProgressView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }
    void setRing(boolean enabled) { ring=enabled; invalidate(); }
    void setCompactRing() { compactRing = true; invalidate(); }
    void setBlocked(boolean value) { if (blocked != value) { blocked = value; invalidate(); } }
    void setComplete(boolean value){if(complete!=value){complete=value;invalidate();}}
    void resetProgress(){fraction=previousFraction=-1;moving=false;complete=false;blocked=false;changeAt=0;invalidate();}
    private float displayedFraction(long now){
        if(!ring||previousFraction<0||fraction<0||!ZeroChillMotion.animationsEnabled(getContext()))return fraction;
        float t=Math.max(0f,Math.min(1f,(now-changeAt)/260f));
        return previousFraction+(fraction-previousFraction)*(1-(1-t)*(1-t));
    }
    void setProgress(float value, boolean animate) {
        if (fraction == value && moving == animate) return;
        long now=SystemClock.uptimeMillis();
        previousFraction=displayedFraction(now);changeAt=now;
        fraction = value; moving = animate; invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d=getResources().getDisplayMetrics().density;
        int accent=AppearanceTheme.accent(getContext());
        boolean animate=moving && ZeroChillMotion.animationsEnabled(getContext()) && isShown()
                && getWindowVisibility()==VISIBLE && getLocalVisibleRect(visible);
        float phase=animate ? (SystemClock.uptimeMillis()%1600L)/1600f : .5f;
        paint.setShader(null);
        if (ring && compactRing) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            if (!complete && !blocked) {
                float radius = Math.min(11 * d, Math.min(x, y) - 2 * d);
                if (radius > 0) {
                    bounds.set(x-radius, y-radius, x+radius, y+radius);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.5f * d);
                    paint.setColor(ColorUtils.setAlphaComponent(accent, 70));
                    canvas.drawOval(bounds, paint);
                    float drawn = displayedFraction(SystemClock.uptimeMillis());
                    float sweep = drawn >= 0 ? 360 * drawn : moving ? 105 : 0;
                    if (sweep > 0) {
                        paint.setColor(accent);
                        canvas.drawArc(bounds, drawn >= 0 ? -90 : phase*360-90, sweep, false, paint);
                    }
                }
            }
            // 14dp filled bolt; only active work gets an animated ring.
            bolt.reset();
            bolt.moveTo(x + 1.5f*d, y - 7*d);
            bolt.lineTo(x - 5.5f*d, y + 1*d);
            bolt.lineTo(x - .5f*d, y + 1*d);
            bolt.lineTo(x - 2*d, y + 7*d);
            bolt.lineTo(x + 5.5f*d, y - 2*d);
            bolt.lineTo(x + .5f*d, y - 2*d);
            bolt.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(blocked ? ColorUtils.setAlphaComponent(AppearanceTheme.mutedText(getContext()), 160)
                    : complete ? ColorUtils.setAlphaComponent(accent, 155) : accent);
            canvas.drawPath(bolt, paint);
            if (!complete && !blocked && (animate || (previousFraction >= 0 && fraction >= 0
                    && previousFraction != fraction && SystemClock.uptimeMillis()-changeAt < 260
                    && ZeroChillMotion.animationsEnabled(getContext()) && isShown()))) postInvalidateDelayed(33);
            return;
        }
        if(ring){
            float radius=Math.min(getWidth(),getHeight())/2f-2*d;
            if(radius<=0)return;
            float x=getWidth()/2f,y=getHeight()/2f;
            bounds.set(x-radius,y-radius,x+radius,y+radius);
            float drawn=displayedFraction(SystemClock.uptimeMillis());
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2*d);
            paint.setColor(ColorUtils.setAlphaComponent(accent,65));canvas.drawOval(bounds,paint);
            float sweep=drawn>=0?360*drawn:moving?105:0;
            float start=drawn>=0?-90:phase*360-90;
            if(sweep>0){
                paint.setStrokeWidth(4*d);paint.setColor(ColorUtils.setAlphaComponent(accent,35));
                canvas.drawArc(bounds,start,sweep,false,paint);
                paint.setStrokeWidth(2.5f*d);paint.setColor(accent);
                canvas.drawArc(bounds,start,sweep,false,paint);
            }
            if(getWidth()>=48*d&&fraction>=0){
                String badge=complete?"✓":Math.round(fraction*100)+"%";
                paint.setTextSize(9*d);paint.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));
                float half=Math.max(10*d,paint.measureText(badge)/2+4*d);
                float bottom=getHeight()-d,top=bottom-14*d;
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xff10161c);
                canvas.drawRoundRect(x-half,top,x+half,bottom,7*d,7*d,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(d);paint.setColor(accent);
                canvas.drawRoundRect(x-half,top,x+half,bottom,7*d,7*d,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(badge,x,(top+bottom-paint.ascent()-paint.descent())/2,paint);
            }
        }else{
            float left=d,right=getWidth()-d,top=d,bottom=getHeight()-d;
            if(right<=left||bottom<=top)return;
            float radius=(bottom-top)/2;
            paint.setStyle(Paint.Style.FILL);paint.setColor(ColorUtils.setAlphaComponent(accent,35));
            canvas.drawRoundRect(left,top,right,bottom,radius,radius,paint);
            float start=left,end=left;
            if(fraction>=0)end=left+(right-left)*fraction;
            else if(moving){float length=(right-left)*.32f;start=left+(right-left-length)*phase;end=start+length;}
            if(end>start){
                int base=ColorUtils.setAlphaComponent(accent,155),glow=ColorUtils.blendARGB(accent,Color.WHITE,.38f);
                paint.setShader(new LinearGradient(start,top,end,bottom,new int[]{base,accent,base},new float[]{0,Math.max(.05f,Math.min(.95f,phase)),1},Shader.TileMode.CLAMP));
                canvas.drawRoundRect(start,top,end,bottom,radius,radius,paint);
                paint.setShader(null);
                paint.setColor(ColorUtils.setAlphaComponent(glow,90));
                canvas.drawRoundRect(start+d,top+d,Math.max(start+d,end-d),top+2*d,d,d,paint);
            }
            // No heavy border on compact tracks.
        }
        if(animate||(ring&&previousFraction>=0&&fraction>=0&&previousFraction!=fraction
                &&SystemClock.uptimeMillis()-changeAt<260&&ZeroChillMotion.animationsEnabled(getContext())&&isShown()))postInvalidateDelayed(33);
    }
    @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);if(visible)invalidate();}
}
