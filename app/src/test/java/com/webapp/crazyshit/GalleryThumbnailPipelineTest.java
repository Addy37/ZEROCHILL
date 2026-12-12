package com.webapp.crazyshit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class, sdk = 35)
public class GalleryThumbnailPipelineTest {
    @Test public void repeatedTransientFailuresPauseOnlyThumbnailAttempts() {
        GalleryThumbnailPipeline.Cooldown cooldown = new GalleryThumbnailPipeline.Cooldown();
        cooldown.failure(502, 10);
        cooldown.failure(502, 20);
        assertFalse(cooldown.skip(21));
        cooldown.failure(503, 30);
        assertTrue(cooldown.skip(31));
        assertFalse(cooldown.skip(30_030));
        cooldown.success();
        assertFalse(cooldown.skip(31));
    }

    @Test public void tailSkeletonsAreBoundedAndNeverCountAsMedia() {
        assertEquals(0, BunkrGalleryAdapter.skeletonCount(0, 2));
        assertEquals(1, BunkrGalleryAdapter.skeletonCount(1, 2));
        assertEquals(4, BunkrGalleryAdapter.skeletonCount(50, 2));
        assertEquals(10, BunkrGalleryAdapter.skeletonCount(50, 5));
    }

    @Test public void preparedFilePromotesPendingTileWithoutScrolling() throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        BunkrGalleryAdapter adapter=new BunkrGalleryAdapter(context,new BunkrGalleryAdapter.Listener(){
            @Override public void onOpen(int position,NativeContentItem item,android.view.View anchor){}
            @Override public void onLongPress(NativeContentItem item,android.view.View anchor){}
        });
        GalleryThumbnailPipeline pipeline=new GalleryThumbnailPipeline(context);
        adapter.setThumbnailPipeline(pipeline);adapter.setBatchEnabled(true);adapter.setBatchActive(false);
        NativeContentItem item=new NativeContentItem(NativeContentItem.KIND_IMAGE,"photo",
                "https://media.cum.st/cache-event-test.jpg","","","https://cum.st/creators/test/example","");
        java.io.File file=PreparedGalleryThumbnails.file(context,item);
        file.getParentFile().mkdirs();file.delete();
        adapter.replace(java.util.Collections.singletonList(item),false);
        assertTrue(adapter.hasPendingThumbnails());
        androidx.recyclerview.widget.RecyclerView list=new androidx.recyclerview.widget.RecyclerView(context);
        list.setAdapter(adapter);
        try {
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(file)){out.write(1);}
            java.lang.reflect.Method event=BunkrGalleryAdapter.class.getDeclaredMethod("onPreparedFiles",java.util.Map.class);
            event.setAccessible(true);event.invoke(adapter,java.util.Collections.singletonMap(item.url,file));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(100,java.util.concurrent.TimeUnit.MILLISECONDS);
            assertFalse(adapter.hasPendingThumbnails());
            assertEquals(1,adapter.getItemCount());
        }finally{list.setAdapter(null);pipeline.close();file.delete();}
    }

    @Test public void reversalDropsObsoleteQueuedPreloadAndPrioritizesVisibleDemand() {
        android.content.Context context = org.robolectric.RuntimeEnvironment.getApplication();
        GalleryThumbnailPipeline pipeline = new GalleryThumbnailPipeline(context);
        NativeContentItem old = testItem("old"), ahead = testItem("ahead"), visible = testItem("visible");
        java.util.List<String> started = new java.util.ArrayList<>();
        try {
            pipeline.setViewport(this, java.util.Map.of(old.url, 101, ahead.url, 202, visible.url, 203), null);
            for (NativeContentItem item : java.util.List.of(old, ahead, visible)) {
                pipeline.enqueueArtwork(item, item.url, () -> {
                    started.add(item.title);
                    return com.bumptech.glide.Glide.with(context).load((String) null);
                });
            }
            pipeline.setViewport(this, java.util.Map.of(ahead.url, 101, visible.url, 0), null);
            assertEquals(2, pipeline.outstanding());
            pipeline.drain();
            assertEquals(java.util.List.of("visible", "ahead"), started);
            assertEquals(2, pipeline.outstanding());
            // Do not tear down work that has already started when the viewport changes again.
            pipeline.clearViewport(this);
            assertEquals(2, pipeline.outstanding());
        } finally {
            pipeline.close();
        }
    }

    private static NativeContentItem testItem(String title) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, title,
                "https://fixture.invalid/" + title, "", "", "", "Fixture", "");
    }

    @Test public void supportsOnlyAffectedProviderStaticPhotosAndVideos() {
        NativeContentItem photo = new NativeContentItem(NativeContentItem.KIND_IMAGE, "photo",
                "https://media.cum.st/test.jpg", "", "", "https://cum.st/creators/test/example", "");
        NativeContentItem video = new NativeContentItem(NativeContentItem.KIND_MEDIA, "video",
                "https://media.cum.st/test.mp4", "", "", photo.uploader, "");
        NativeContentItem gif = new NativeContentItem(NativeContentItem.KIND_IMAGE, "gif",
                "https://media.cum.st/test.gif", "", "", photo.uploader, "");
        NativeContentItem other = new NativeContentItem(NativeContentItem.KIND_IMAGE, "photo",
                "https://example.invalid/test.jpg", "", "", "https://example.invalid/profile", "");
        assertTrue(GalleryThumbnailPipeline.supports(photo));
        assertTrue(GalleryThumbnailPipeline.supports(video));
        assertFalse(GalleryThumbnailPipeline.supports(gif));
        assertFalse(GalleryThumbnailPipeline.supports(other));
    }
}
