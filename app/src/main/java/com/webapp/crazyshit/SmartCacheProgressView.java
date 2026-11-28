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
    private float fraction = -1;
    private boolean moving, ring;
    SmartCacheProgressView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }
    void setRing(boolean enabled) { ring=enabled; invalidate(); }
    void setProgress(float value, boolean animate) {
        if (fraction == value && moving == animate) return;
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
        if(ring){
            float radius=Math.min(getWidth(),getHeight())/2f-2*d;
            if(radius<=0)return;
            float x=getWidth()/2f,y=getHeight()/2f;
            bounds.set(x-radius,y-radius,x+radius,y+radius);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(3*d);
            paint.setColor(ColorUtils.setAlphaComponent(accent,85));canvas.drawOval(bounds,paint);
            paint.setColor(accent);
            if(fraction>=0)canvas.drawArc(bounds,-90,360*fraction,false,paint);
            else if(moving)canvas.drawArc(bounds,phase*360-90,105,false,paint);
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
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(d);
            paint.setColor(ColorUtils.setAlphaComponent(accent,80));
            canvas.drawRoundRect(left,top,right,bottom,radius,radius,paint);
        }
        if(animate)postInvalidateDelayed(33);
    }
    @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);if(visible)invalidate();}
}
