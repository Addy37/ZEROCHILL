package com.webapp.crazyshit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Offline reference captures of the two production hubs, restyled in place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InterfaceStyleScreenshotTest {
    private val width = 393
    private val height = 1330

    @Test fun emptyAndRetryStatesStayReachableInEveryStyle() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val shows = ShowsHubView(host, {}, {}, {})
            host.setContentView(shows)
            val status = ReflectionHelpers.getField<TextView>(shows, "loadingLabel")
            var retries = 0
            for (style in InterfaceStyle.values()) {
                shows.setInterfaceStyle(style)
                shows.setRetry { retries++ }
                assertEquals(View.VISIBLE, status.visibility)
                shows.finishLoading()
                assertTrue(status.text.contains("Tap to retry"))
                assertTrue(status.isEnabled)
                status.performClick()
                assertEquals(style.ordinal + 1, retries)
                assertTrue(status.text.contains("Loading Shows"))
            }
        }
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val onlyFap = OnlyFapHubView(host, object : OnlyFapHubView.Listener {
                override fun onOpenCreator(creator: NativeContentItem) {}
                override fun onSearch() {}
                override fun onViewAllFavorites() {}
            })
            host.setContentView(onlyFap)
            onlyFap.close()
            val status = ReflectionHelpers.getField<TextView>(onlyFap, "loadingLabel")
            var retries = 0
            onlyFap.setPreferenceChanged { retries++ }
            for (style in InterfaceStyle.values()) {
                onlyFap.clear()
                onlyFap.setInterfaceStyle(style)
                assertEquals(View.VISIBLE, status.visibility)
                assertTrue(status.text.contains("Loading creators"))
                onlyFap.finishLoading()
                assertTrue(status.text.contains("Tap to retry"))
                assertTrue(status.isClickable)
                status.performClick()
                assertEquals(style.ordinal + 1, retries)
            }
        }
    }

    @Test fun showsStylesKeepTheHeroAndAttachedArtwork() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            AppearanceTheme.prefs(host).edit().remove(AppearanceTheme.KEY_INTERFACE_STYLE).commit()
            for (heading in listOf(ShowsShelfHeading.CRAZY_CATEGORIES,
                ShowsShelfHeading.BADDIEHUB))
                checkNotNull(ShowsWordmark.decode(host.resources, heading.artwork))
            val hub = ShowsHubView(host, {}, {}, {})
            host.setContentView(hub)
            fun category(title: String, hostName: String) =
                    NativeContentItem(NativeContentItem.KIND_CATEGORY, title,
                        "https://$hostName/category/" + title.lowercase().replace(" ", "-"),
                        "", "", "", "")
            val categories = listOf("Funny", "Gallery Dumps", "WTF", "Verified User Submissions")
                .map { category(it, "crazyshit.com") }
            val baddie = listOf("Outdoor", "Only Fans", "Muscle")
                .map { category(it, "baddiehub.com") }
            (categories + baddie).forEach { item ->
                for (banner in if (item == categories[1]) listOf(false, true) else listOf(false)) {
                    val id = ShowsArtCatalog.lookup(item.url, item.title, banner)
                    check(id != 0)
                    checkNotNull(ShowsWordmark.decode(host.resources, id))
                }
            }
            hub.setCategories(categories)
            hub.setBaddieHubCategories(baddie)
            hub.finishLoading()
            ReflectionHelpers.setField(hub, "heroItems", categories)
            ReflectionHelpers.callInstanceMethod<Unit>(hub, "showHero",
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 1),
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
            val hero = ReflectionHelpers.getField<ImageView>(hub, "heroImage")
            hero.setImageBitmap(artwork(960, 540, 1))
            val heroDrawable = hero.drawable
            assertTrue(heroDrawable != null)
            for (style in InterfaceStyle.values()) {
                hub.setInterfaceStyle(style)
                layout(hub)
                fillRail(hub, "categoryShelf", false)
                fillRail(hub, "baddieHubCategoryShelf", true)
                assertSame(heroDrawable, hero.drawable)
                assertEquals("Gallery Dumps", ReflectionHelpers.getField<NativeContentItem>(hub, "heroItem").title)
                capture(hub, "interface-shows-${slug(style)}")
            }
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            val themed = AppearanceTheme.prefs(host)
            themed.edit().putBoolean(AppearanceTheme.KEY_BRANDED_TITLES, true).commit()
            try {
                hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
                layout(hub)
                fillRail(hub, "categoryShelf", false)
                fillRail(hub, "baddieHubCategoryShelf", true)
                assertSame(heroDrawable, hero.drawable)
                val title = ReflectionHelpers.getField<TextView>(hub, "heroTitle")
                assertEquals(ShowsWordmark.titleInk(AppearanceTheme.accent(host)), title.currentTextColor)
                capture(hub, "interface-shows-material-3-titles")
            } finally {
                themed.edit().remove(AppearanceTheme.KEY_BRANDED_TITLES).commit()
            }
        }
    }

    @Test fun classicSeriesUsePortraitCoversAlongsideWideWeeklyThumbnails() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val hub = ShowsHubView(host, {}, {}, {})
            host.setContentView(hub)
            hub.setInterfaceStyle(InterfaceStyle.CLASSIC)
            hub.setThisWeek(listOf("Coastal railway", "Mountain lookout", "A walk through the old town",
                "The last ferry", "Storm over the bay", "Across the valley").mapIndexed { i, title ->
                NativeContentItem(NativeContentItem.KIND_MEDIA, title,
                    "https://crazyshit.com/cnt/medias/${100 + i}/fixture", "", "", "", "")
            })
            hub.setCrazyShit(listOf("Northern trails", "Stories from the coast", "Roads less traveled",
                "Valley archives", "Beyond the ridge", "Night crossings").mapIndexed { i, title ->
                NativeContentItem(NativeContentItem.KIND_SERIES, title,
                    "https://crazyshit.com/series/fixture_$i/", "", "", "", "")
            })
            hub.finishLoading()
            layout(hub)

            val weekly = ReflectionHelpers.getField<Any>(hub, "thisWeekShelf")
            val weeklyRail = ReflectionHelpers.getField<RecyclerView>(weekly, "rail")
            val series = ReflectionHelpers.getField<Any>(hub, "crazyShelf")
            val seriesRail = ReflectionHelpers.getField<RecyclerView>(series, "rail")
            val weeklyHolder = weeklyRail.getChildViewHolder(weeklyRail.getChildAt(0))
            val seriesHolder = seriesRail.getChildViewHolder(seriesRail.getChildAt(0))
            val clip = ReflectionHelpers.getField<ImageView>(weeklyHolder, "image")
            val cover = ReflectionHelpers.getField<ImageView>(seriesHolder, "image")
            val caption = ReflectionHelpers.getField<TextView>(seriesHolder, "title")
            assertTrue(clip.width > clip.height)
            assertEquals(cover.width * 3, cover.height * 2)
            assertEquals(ImageView.ScaleType.FIT_CENTER, cover.scaleType)
            assertTrue(caption.top >= cover.bottom)
            fillRail(hub, "thisWeekShelf", false)
            for (i in 0 until seriesRail.childCount) {
                val holder = seriesRail.getChildViewHolder(seriesRail.getChildAt(i))
                ReflectionHelpers.getField<ImageView>(holder, "image").setImageBitmap(artwork(300, 450, i))
            }
            val shelves = ReflectionHelpers.getField<View>(hub, "body")
            shelves.setBackgroundColor(Color.BLACK)
            capture(shelves, "interface-shows-classic-series", shelves.height)
        }
    }

    @Test fun showsCaptionRestylesInPlaceWhenTitlesChanges() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val prefs = AppearanceTheme.prefs(host)
            prefs.edit().putString(AppearanceFont.KEY_HEADING, AppearanceFont.ROAD_RAGE.name)
                .putString(AppearanceFont.KEY_APP, AppearanceFont.GEIST.name).commit()
            checkNotNull(ShowsWordmark.decode(host.resources, ShowsShelfHeading.WEEK.artwork))
            val hub = ShowsHubView(host, {}, {}, {})
            host.setContentView(hub)
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            hub.setThisWeek(listOf("Coastal railway", "Mountain lookout", "The last ferry").mapIndexed { i, title ->
                NativeContentItem(NativeContentItem.KIND_MEDIA, title,
                    "https://crazyshit.com/cnt/medias/${100 + i}/fixture", "", "", "", "")
            })
            hub.finishLoading()
            layout(hub)
            fillRail(hub, "thisWeekShelf", false)
            val shelf = ReflectionHelpers.getField<Any>(hub, "thisWeekShelf")
            val rail = ReflectionHelpers.getField<RecyclerView>(shelf, "rail")
            val holder = rail.getChildViewHolder(rail.getChildAt(0))
            val title = ReflectionHelpers.getField<TextView>(holder, "title")
            val image = ReflectionHelpers.getField<ImageView>(holder, "image")
            val originalColor = title.currentTextColor
            val originalArtwork = image.drawable
            val originalHeight = holder.itemView.layoutParams.height
            val expected = TextView(host)
            expected.typeface = android.graphics.Typeface.create("sans-serif-medium", 0)
            AppearanceFont.heading(expected)
            assertEquals(expected.typeface, title.typeface)
            prefs.edit().putBoolean(AppearanceTheme.KEY_BRANDED_TITLES, true).commit()
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            assertEquals(ShowsWordmark.titleInk(AppearanceTheme.accent(host)), title.currentTextColor)
            assertNotEquals(originalColor, title.currentTextColor)
            assertSame(originalArtwork, image.drawable)
            assertEquals(originalHeight, holder.itemView.layoutParams.height)
            capture(hub, "interface-shows-themed-card-titles", 495)
            prefs.edit().remove(AppearanceTheme.KEY_BRANDED_TITLES).commit()
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            assertEquals(originalColor, title.currentTextColor)
            assertEquals(expected.typeface, title.typeface)
        }
    }

    @Test fun materialCardsSwitchIllustratedPosterTitlesInPlace() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val prefs = AppearanceTheme.prefs(host)
            prefs.edit().putString(AppearanceTheme.KEY_ACCENT, "#FC9C67").commit()
            fun item(kind: String, title: String, url: String) =
                NativeContentItem(kind, title, url, "", "", "", "")
            val series = item(NativeContentItem.KIND_SERIES, "Favorites", "https://efukt.com/series/favorites/")
            val gallery = item(NativeContentItem.KIND_CATEGORY, "Gallery Dumps",
                "https://crazyshit.com/category/gallery-dumps/")
            val seriesItems = listOf(series, item(NativeContentItem.KIND_SERIES, "Camtastrophes",
                "https://efukt.com/series/camtastrophes/"),
                item(NativeContentItem.KIND_SERIES, "Caught Compilations", "https://efukt.com/series/caught-compilations/"),
                item(NativeContentItem.KIND_SERIES, "Public Degeneracy", "https://efukt.com/series/public-degeneracy/"))
            val categoryItems = listOf(gallery) + listOf("Funny", "Bizarre", "Animals").map {
                item(NativeContentItem.KIND_CATEGORY, it, "https://crazyshit.com/category/" + it.lowercase() + "/")
            }
            listOf(ShowsShelfHeading.EFUKT, ShowsShelfHeading.CRAZY_CATEGORIES).forEach {
                checkNotNull(ShowsWordmark.decode(host.resources, it.artwork))
            }
            (seriesItems + categoryItems).forEach {
                val resource = ShowsArtCatalog.lookup(it.url, it.title, false)
                assertTrue(resource != 0)
                checkNotNull(ShowsWordmark.decode(host.resources, resource))
            }
            val hub = ShowsHubView(host, {}, {}, {})
            host.setContentView(hub)
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            hub.setEfukt(seriesItems)
            hub.setCategories(categoryItems)
            hub.finishLoading()
            layout(hub)
            val shelves = listOf("efuktShelf", "categoryShelf")
            shelves.forEach { fillRail(hub, it, true) }
            val firstItems = listOf(series, gallery)
            val cards = shelves.map {
                val shelf = ReflectionHelpers.getField<Any>(hub, it)
                val rail = ReflectionHelpers.getField<RecyclerView>(shelf, "rail")
                rail.getChildAt(0) as com.google.android.material.card.MaterialCardView
            }
            val posterViews = cards.map { it.getChildAt(0) as ShowsPosterImage }
            val captions = cards.map { it.getChildAt(1) as TextView }
            val covers = posterViews.map { it.drawable }
            val heights = cards.map { it.height }
            val radii = cards.map { it.radius }
            val originalPosterHeights = posterViews.map { it.height }
            posterViews.forEach { assertNull(ReflectionHelpers.getField<Any?>(it, "lettering")) }
            captions.forEach { assertEquals(View.VISIBLE, it.visibility) }

            prefs.edit().putBoolean(AppearanceTheme.KEY_BRANDED_TITLES, true).commit()
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            layout(hub)

            cards.forEachIndexed { i, card ->
                val poster = posterViews[i]
                val wordmark = ReflectionHelpers.getField<ShowsWordmark>(poster, "art")
                assertTrue(wordmark.ready())
                assertEquals(0xFFFC9C67.toInt(), ReflectionHelpers.getField<Int>(wordmark, "titleAccent"))
                assertEquals(ShowsArtCatalog.lookup(firstItems[i].url, firstItems[i].title, false),
                    ReflectionHelpers.getField<Int>(wordmark, "resource"))
                assertEquals(View.GONE, captions[i].visibility)
                assertSame(covers[i], poster.drawable)
                assertEquals(heights[i], card.height)
                assertEquals(radii[i], card.radius)
                assertTrue(poster.height > originalPosterHeights[i])
                assertEquals("Open " + firstItems[i].title, card.contentDescription)
            }
            val body = ReflectionHelpers.getField<View>(hub, "body")
            body.setBackgroundColor(Color.BLACK)
            capture(body, "interface-shows-material-3-poster-artwork", body.height)

            prefs.edit().remove(AppearanceTheme.KEY_BRANDED_TITLES).commit()
            hub.setInterfaceStyle(InterfaceStyle.MATERIAL_3)
            layout(hub)
            posterViews.forEachIndexed { i, poster ->
                assertEquals(originalPosterHeights[i], poster.height)
                assertSame(covers[i], poster.drawable)
                assertNull(ReflectionHelpers.getField<Any?>(poster, "lettering"))
                val wordmark = ReflectionHelpers.getField<ShowsWordmark>(poster, "art")
                assertNull(ReflectionHelpers.getField<Any?>(wordmark, "titleAccent"))
                assertEquals(View.VISIBLE, captions[i].visibility)
            }
            assertTrue(!ShowsPosterImage.usesTitleArtwork(InterfaceStyle.MATERIAL_3, true, 1.5f))
        }
    }

    @Test fun onlyFapStylesKeepTheHeroAndAttachedArtwork() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            AppearanceTheme.prefs(host).edit().remove(AppearanceTheme.KEY_INTERFACE_STYLE).commit()
            for (heading in listOf("New Creators", "Hot", "Popular", "Discover"))
                checkNotNull(ShowsWordmark.decode(host.resources, OnlyFapShelfHeading.artwork(heading)))
            val hub = OnlyFapHubView(host, object : OnlyFapHubView.Listener {
                override fun onOpenCreator(creator: NativeContentItem) {}
                override fun onSearch() {}
                override fun onViewAllFavorites() {}
            })
            host.setContentView(hub)
            // Keep this screenshot fully local: stop startup discovery and use synthetic rows.
            hub.close()
            hub.clear()
            val names = listOf("Alexandra Rivera Monroe", "Morgan Vale", "Avery Stone",
                "Taylor Brooks", "Casey Rivers", "Jordan North")
            val creators = names.mapIndexed { index, name ->
                NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                    "https://fapello.com/visual-fixture-$index/", "", "", "", "",
                    "Art and travel", "visual-fixture-$index")
            }
            hub.setNewCreators(creators)
            hub.setHot(creators.reversed())
            hub.setPopular(creators)
            hub.setTrending(creators)
            hub.finishLoading()
            ReflectionHelpers.callInstanceMethod<Unit>(hub, "bindHeroCopy",
                ReflectionHelpers.ClassParameter.from(NativeContentItem::class.java, creators[0]))
            ReflectionHelpers.getField<View>(hub, "heroAction").apply {
                visibility = View.VISIBLE
                contentDescription = "Open ${creators[0].title} gallery"
            }
            val hero = ReflectionHelpers.getField<ImageView>(hub, "heroImage")
            hero.setImageBitmap(artwork(720, 1280, 2))
            val heroDrawable = hero.drawable
            assertTrue(heroDrawable != null)
            val selector = ReflectionHelpers.getField<android.widget.TextView>(hub, "preferenceSelector")
            val selectorText = selector.text
            val selectorColor = selector.currentTextColor
            for (style in InterfaceStyle.values()) {
                hub.setInterfaceStyle(style)
                layout(hub)
                for (shelf in listOf("trendingShelf", "newShelf", "hotShelf", "popularShelf"))
                    fillRail(hub, shelf, true)
                assertSame(heroDrawable, hero.drawable)
                assertEquals("Alexandra Rivera Monroe",
                    ReflectionHelpers.getField<android.widget.TextView>(hub, "heroTitle").text.toString())
                capture(hub, "interface-onlyfap-${slug(style)}")
            }
            hub.setInterfaceStyle(InterfaceStyle.ZEROCHILL)
            assertSame(selectorText, selector.text)
            assertEquals(selectorColor, selector.currentTextColor)
            assertSame(heroDrawable, hero.drawable)
        }
    }

    private fun fillRail(hub: Any, shelfName: String, portrait: Boolean) {
        val shelf = ReflectionHelpers.getField<Any>(hub, shelfName)
        val rail = ReflectionHelpers.getField<RecyclerView>(shelf, "rail")
        for (i in 0 until rail.childCount) {
            val holder = rail.getChildViewHolder(rail.getChildAt(i))
            ReflectionHelpers.getField<ImageView>(holder, "image")
                .setImageBitmap(artwork(if (portrait) 300 else 800,
                    if (portrait) 480 else 450, i + 3))
        }
    }

    private fun layout(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    private fun capture(view: View, name: String, captureHeight: Int = height) {
        val directory = System.getProperty("zerochill.visual.baselines")
            ?: error("Set zerochill.visual.baselines for toolkit screenshots")
        val target = File(directory, "$name.png")
        if (System.getProperty("roborazzi.test.verify") == "true")
            check(target.isFile) { "Missing baseline $name" }
        val bitmap = Bitmap.createBitmap(width, captureHeight, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        bitmap.captureRoboImage(target)
    }

    private fun slug(style: InterfaceStyle) = style.name.lowercase().replace('_', '-')

    /** Synthetic landscape and portrait art. No image URL is ever loaded. */
    private fun artwork(w: Int, h: Int, seed: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sky = intArrayOf(0xff2d748e.toInt(), 0xff72659e.toInt(), 0xffc58d78.toInt())
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), sky, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        paint.color = 0xfff2d8aa.toInt()
        canvas.drawCircle(w * (0.25f + seed % 3 * .17f), h * .24f, w * .08f, paint)
        for (layer in 0..2) {
            val ridge = Path().apply {
                moveTo(0f, h.toFloat())
                for (x in 0..8) lineTo(w * x / 8f,
                    h * (.46f + layer * .13f + ((x * 17 + seed * 11) % 7) * .025f))
                lineTo(w.toFloat(), h.toFloat())
                close()
            }
            paint.color = intArrayOf(0xff556284.toInt(), 0xff344962.toInt(), 0xff1b3141.toInt())[layer]
            canvas.drawPath(ridge, paint)
        }
        return bitmap
    }
}
