package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsBaddieCoversTest {
    @Test public void originalDimensionsDecideAndOldGenerationCannotPublish() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> {}, item -> {}, item -> {});
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Example",
                "https://baddiehub.com/category/example/", "https://example.com/directory", "", "", "");
        NativeContentItem other = new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Other",
                "https://baddiehub.com/category/other/", "", "", "", "");
        hub.setBaddieHubCategories(Arrays.asList(item, other));
        RecyclerView rail = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, "baddieHubCategoryShelf"), "rail");
        ((android.view.ViewGroup) rail.getParent()).removeView(rail);
        activity.setContentView(rail);
        rail.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(rail.getLayoutParams().height > 0 ? rail.getLayoutParams().height : 440,
                        View.MeasureSpec.EXACTLY));
        rail.layout(0, 0, 320, rail.getMeasuredHeight());
        List<String> attempts = new ArrayList<>();
        List<Integer> resolved = new ArrayList<>();
        ShowsBaddieCovers covers = new ShowsBaddieCovers(rail, new ShowsBaddieCovers.Host() {
            public NativeContentItem category(int position) { return position == 0 ? item : other; }
            public void resolved(int position) { resolved.add(position); }
            public RequestBuilder<Drawable> request(NativeContentItem choice) {
                attempts.add(choice.imageUrl);
                Bitmap art = "empty".equals(choice.imageUrl)
                        ? Bitmap.createBitmap(160, 220, Bitmap.Config.ARGB_8888)
                        : ShowsPosterGalleryTest.artwork("unique".equals(choice.imageUrl) ? 3 : 1,
                                !"wide".equals(choice.imageUrl));
                return Glide.with(rail).load(art).dontTransform().override(148, 206);
            }
        });
        assertEquals("", covers.display(item).imageUrl);
        choose(covers, item, 0, 0, "wide", "portrait", "unused");
        covers.stop(true);
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS);
        assertNull(covers.verified(item));
        assertTrue(resolved.isEmpty());
        attempts.clear();
        choose(covers, item, 1, 0, "wide", "portrait", "unused");
        for (int i = 0; i < 150 && resolved.isEmpty(); i++) {
            Thread.sleep(4);
            ShadowLooper.idleMainLooper(5, TimeUnit.MILLISECONDS);
        }
        assertEquals(Arrays.asList("wide", "portrait"), attempts);
        assertEquals(Collections.singletonList(0), resolved);
        assertEquals("portrait", covers.display(item).imageUrl);
        assertEquals(item.url, covers.display(item).url);
        assertEquals("https://example.com/directory", item.imageUrl);
        covers.stop(false);
        attempts.clear();
        choose(covers, other, 2, 1, "alias", "empty", "unique");
        for (int i = 0; i < 150 && resolved.size() < 2; i++) {
            Thread.sleep(4);
            ShadowLooper.idleMainLooper(5, TimeUnit.MILLISECONDS);
        }
        assertEquals(Arrays.asList("alias", "empty", "unique"), attempts);
        assertEquals(Arrays.asList(0, 1), resolved);
        assertEquals("portrait", covers.display(item).imageUrl);
        assertEquals("unique", covers.display(other).imageUrl);
        covers.stop(true);
        assertNull(covers.verified(item));
        assertNull(covers.verified(other));
    }

    private static void choose(ShowsBaddieCovers covers, NativeContentItem item, int token,
                               int position, String... choices) {
        ReflectionHelpers.callInstanceMethod(covers, "tryImage",
                ReflectionHelpers.ClassParameter.from(int.class, token),
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item),
                ReflectionHelpers.ClassParameter.from(int.class, position),
                ReflectionHelpers.ClassParameter.from(List.class, Arrays.asList(choices)),
                ReflectionHelpers.ClassParameter.from(int.class, 0));
    }
}
