package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SectionTitleTest {
    @Test public void keepsThemedAccentOnValidAndShortenedLabels() {
        Context context = RuntimeEnvironment.getApplication();
        AppearanceTheme.setAccent(context, AppearanceTheme.Accent.PURPLE);
        for (String title : new String[]{"Library", "Libra"}) {
            SpannableString styled = ZeroChillUi.sectionTitle(context, title, 3, 7);
            ForegroundColorSpan[] colors =
                    styled.getSpans(0, styled.length(), ForegroundColorSpan.class);
            assertEquals(title, styled.toString());
            assertEquals(2, colors.length);
            assertEquals(0, styled.getSpanStart(colors[0]));
            assertEquals(3, styled.getSpanStart(colors[1]));
            assertEquals(title.length(), styled.getSpanEnd(colors[1]));
            assertEquals(AppearanceTheme.accent(context), colors[1].getForegroundColor());
        }
    }

    @Test public void invalidOrSplitCharacterRangeDoesNotBlockTabSelection() {
        Context context = RuntimeEnvironment.getApplication();
        for (SpannableString styled : new SpannableString[]{
                ZeroChillUi.sectionTitle(context, "Lib", 3, 7),
                ZeroChillUi.sectionTitle(context, "Lib", 2, 1),
                ZeroChillUi.sectionTitle(context, "Lib", -8, -1),
                ZeroChillUi.sectionTitle(context, "A\uD83D\uDCA0", 1, 2)}) {
            assertEquals(1, styled.getSpans(0, styled.length(), ForegroundColorSpan.class).length);
        }
        assertEquals(0, ZeroChillUi.sectionTitle(context, "", 3, 7).length());
    }
}
