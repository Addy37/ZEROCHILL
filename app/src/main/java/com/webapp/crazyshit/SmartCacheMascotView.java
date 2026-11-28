package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Local theme-aware Smart Cache mark; no emoji, bitmaps, or remote artwork. */
final class SmartCacheMascotView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final java.util.Map<String,Path> paths=new java.util.HashMap<>();
    SmartCacheMascotView(Context context){super(context);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    private void shape(Canvas c,String data,int fill,int stroke,float width){
        Path p=paths.get(data);
        if(p==null){p=androidx.core.graphics.PathParser.createPathFromPathData(data);paths.put(data,p);}
        if(fill!=Color.TRANSPARENT){paint.setStyle(Paint.Style.FILL);paint.setColor(fill);c.drawPath(p,paint);}
        if(stroke!=Color.TRANSPARENT){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(width);paint.setColor(stroke);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeCap(Paint.Cap.ROUND);c.drawPath(p,paint);}
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float scale=Math.min(getWidth(),getHeight())/100f;
        if(scale<=0)return;
        c.save();c.translate((getWidth()-100*scale)/2,(getHeight()-100*scale)/2);c.scale(scale,scale);
        int accent=AppearanceTheme.accent(getContext()),black=0xff05090c,white=0xfff7fafc;
        int bright=ColorUtils.blendARGB(accent,white,.25f);
        shape(c,"M17,36 L13,8 Q28,13 34,29 L31,38 Z M58,36 L63,8 Q49,13 44,29 L47,38 Z",black,accent,3);
        shape(c,"M18,32 Q27,23 40,26 Q54,23 63,32 Q70,47 64,66 Q57,82 40,84 Q23,82 15,66 Q9,47 18,32 Z",black,accent,3.2f);
        shape(c,"M24,40 L34,51 M34,40 L24,51",Color.TRANSPARENT,white,4);
        shape(c,"M45,48 Q52,42 59,46 M45,42 L59,39",Color.TRANSPARENT,bright,3.4f);
        shape(c,"M20,59 Q40,70 60,59 L56,68 L51,64 L47,74 L42,67 L36,75 L31,66 L26,70 Z",white,Color.TRANSPARENT,0);
        shape(c,"M39,70 Q45,66 51,70 L48,81 Q42,85 39,77 Z",accent,Color.TRANSPARENT,0);
        shape(c,"M83,5 L62,46 L76,46 L60,95 L97,37 L82,37 L95,5 Z",accent,bright,2);
        shape(c,"M64,59 Q71,54 76,60 L80,66 Q82,72 76,76 L70,77 L65,73 Q59,68 64,59 Z",black,accent,2.5f);
        shape(c,"M65,61 L75,64 M63,67 L74,70",Color.TRANSPARENT,bright,1.8f);
        c.restore();
    }
}
