package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/** Reuses the full onboarding character, not the launcher/splash insignia. */
final class SmartCacheMascotView extends View {
    private WizardMascotArt art;
    private int color;
    SmartCacheMascotView(Context context){super(context);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        int accent=AppearanceTheme.accent(getContext());
        if(art==null||color!=accent){color=accent;art=new WizardMascotArt(getContext(),accent);}
        float size=Math.min(getWidth(),getHeight());
        art.draw(canvas,(getWidth()-size)/2,(getHeight()-size)/2,size,WizardMascotArt.LIGHTNING,0f);
    }
}
