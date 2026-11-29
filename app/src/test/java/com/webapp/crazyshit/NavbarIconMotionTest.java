package com.webapp.crazyshit;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class NavbarIconMotionTest {
    @Test public void characterReturnsToOriginalPoseAndHeartPopsOnce() {
        for (float t : new float[]{0,1}) {
            assertEquals(0f,NavbarIconMotion.hair(t),.0001f);
            assertEquals(0f,NavbarIconMotion.leg(t),.0001f);
            assertEquals(0f,NavbarIconMotion.fork(t),.0001f);
            assertEquals(0f,NavbarIconMotion.heartSize(t),.0001f);
        }
        assertEquals(1f,NavbarIconMotion.hair(.27f),.0001f);
        assertEquals(-48f,NavbarIconMotion.leg(.34f),.0001f);
        assertEquals(37f,NavbarIconMotion.fork(.57f),.0001f);
        assertEquals(1f,NavbarIconMotion.heartSize(.57f),.0001f);
        assertEquals(0f,NavbarIconMotion.heartSize(.58f),.0001f);
        assertEquals(1050,NavbarIconMotion.duration(2));
    }
    @Test public void allFourIconsDrawAtNavbarSizeAcrossTheirTimelines() {
        NavbarIconMotion motion=new NavbarIconMotion();
        Bitmap image=Bitmap.createBitmap(26,26,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        for(int index=0;index<4;index++) {
            for(int frame=0;frame<=20;frame++)
                motion.draw(canvas,index,frame/20f,0xff00ddff,26,26);
            assertTrue(NavbarIconMotion.duration(index)>0);
            assertTrue(NavbarIconMotion.duration(index)<=1100);
        }
    }
}
