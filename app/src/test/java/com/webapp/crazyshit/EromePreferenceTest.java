package com.webapp.crazyshit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.view.View;
import android.webkit.CookieManager;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class EromePreferenceTest {
    @Implements(value = Jsoup.class, isInAndroidSdk = false)
    public static class Wire {
        static int preferenceStatus, preferences, searches;
        static String preferenceCookies, searchCookies;

        @Implementation protected static Connection connect(String url) {
            boolean preference = url.equals(EromeRepository.ORIGIN + "/version/all");
            if (!preference && !url.startsWith(EromeRepository.ORIGIN + "/search?"))
                throw new AssertionError("Unexpected provider request");
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        if ("header".equals(method.getName()) && args.length == 2 && "Cookie".equals(args[0])) {
                            if (preference) preferenceCookies = (String) args[1];
                            else searchCookies = (String) args[1];
                        }
                        if ("execute".equals(method.getName())) {
                            if (preference) preferences++; else searches++;
                            return Proxy.newProxyInstance(Connection.Response.class.getClassLoader(),
                                    new Class<?>[]{Connection.Response.class}, (r, m, a) -> switch (m.getName()) {
                                        case "url" -> URI.create(url).toURL();
                                        case "statusCode" -> preference ? preferenceStatus : 200;
                                        case "headers" -> preference && preferenceStatus == 302
                                                ? Collections.singletonList("erome_version=target; path=/; secure")
                                                : Collections.emptyList();
                                        case "parse" -> Jsoup.parse(preference ? "<title>Just a moment</title>"
                                                : "<div class='album'><a class='album-link' href='/a/Abcd1234'>"
                                                + "Landscape</a></div>", url);
                                        default -> null;
                                    });
                        }
                        return method.getReturnType().isInstance(proxy) ? proxy : null;
                    });
        }
    }

    @Test @Config(shadows = Wire.class)
    public void searchReusesVerificationCookieOnPreferenceRequestAndThenUsesTheSavedVersion() throws Exception {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        CookieManager.getInstance().setCookie(EromeRepository.ORIGIN + "/", "session=verified; path=/; secure");
        CookieManager.getInstance().setCookie("https://other.example/", "unrelated=private; path=/; secure");
        Wire.preferences = Wire.searches = 0;
        Wire.preferenceStatus = 302;
        EromeRepository repository = new EromeRepository();
        assertEquals(1, repository.search(app, "nature", 1).items.size());
        assertTrue(Wire.preferenceCookies.contains("session=verified"));
        assertFalse(Wire.preferenceCookies.contains("unrelated"));
        assertTrue(Wire.searchCookies.contains("erome_version=target"));
        assertTrue(Wire.searchCookies.contains("session=verified"));
        assertEquals(1, repository.search(app, "coast", 1).items.size());
        assertEquals(1, Wire.preferences);
        assertEquals(2, Wire.searches);
    }

    @Test @Config(shadows = Wire.class)
    public void preferenceDenialsStopBeforeSearchAndDiagnosticsNeverContainTheQuery() {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        ZeroChillDiagnostics.initialize(app);
        Wire.preferences = Wire.searches = 0;
        for (int status : new int[]{200, 403, 429}) {
            Wire.preferenceStatus = status;
            assertThrows(EromePages.AccessException.class,
                    () -> new EromeRepository().search(app, "private-query", 1));
        }
        assertEquals(3, Wire.preferences);
        assertEquals(0, Wire.searches);
        String report = ZeroChillDiagnostics.report(ZeroChillDiagnostics.Area.SEARCH);
        assertTrue(report.contains("EROME PREPARATION"));
        assertTrue(report.contains("HTTP 429"));
        assertFalse(report.contains("private-query"));
    }

    @Test public void onlyTheSitesFivePreferencesAreAddressableAndTheyStayIndependent() {
        var host = Robolectric.buildActivity(Activity.class).setup();
        assertEquals(EromePreference.Choice.ALL, EromePreference.get(host.get()));
        assertEquals("https://www.erome.com/version/straight",
                EromePreference.versionUrl(EromePreference.Choice.STRAIGHT));
        assertEquals("https://www.erome.com/version/hentai",
                EromePreference.versionUrl(EromePreference.Choice.HENTAI));
        assertNull(EromePreference.Choice.fromSlug("lesbian"));
        assertEquals(5, SearchProviderControls.supported(SearchPanel.Scope.EROME).size());
        assertTrue(SearchProviderControls.supported(SearchPanel.Scope.SHOWS).isEmpty());
        assertEquals(5, SearchProviderControls.supported(SearchPanel.Scope.ONLYFAP).size());
        EromePreference.set(host.get(), EromePreference.Choice.GAY);
        assertEquals(EromePreference.Choice.GAY, EromePreference.get(host.get()));
        assertEquals("", EromePreference.applied(host.get()));
        assertFalse(EromePreference.hasVersionCookie(Collections.singletonList("erome_session=abc")));
        assertFalse(EromePreference.hasVersionCookie(Collections.singletonList("other_erome_version=abc")));
        assertFalse(EromePreference.hasStoredVersion("session=abc; other_erome_version=old; erome_version= "));
        assertTrue(EromePreference.hasStoredVersion("session=abc; erome_version=new; other=xyz"));
        assertFalse(EromePreference.hasVersionCookie(Collections.singletonList("erome_version=; Max-Age=0")));
        assertTrue(EromePreference.hasVersionCookie(Arrays.asList(
                "XSRF-TOKEN=abc",
                "erome_version=opaque; Max-Age=31536000; path=/; domain=.erome.com; secure; httponly")));
    }

    @Test public void aLateResponseCannotOverwriteTheNewerFilterCookie() {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        EromePreference.set(app, EromePreference.Choice.TRANS);
        assertTrue(EromeRepository.acceptPreference(app, EromePreference.Choice.TRANS, 302,
                Collections.singletonList("erome_version=latest; path=/; secure")));
        assertFalse(EromeRepository.acceptPreference(app, EromePreference.Choice.ALL, 302,
                Collections.singletonList("erome_version=stale; path=/; secure")));
        assertEquals("trans", EromePreference.applied(app));
        assertTrue(CookieManager.getInstance().getCookie(EromeRepository.ORIGIN + "/")
                .contains("erome_version=latest"));
    }

    @Test public void aVersionRedirectStoresTheCookieWithoutFilteringResultsLocally() {
        var host = Robolectric.buildActivity(Activity.class).setup();
        EromePreference.set(host.get(), EromePreference.Choice.TRANS);
        assertTrue(new EromeRepository().acceptPreference(host.get(), EromePreference.Choice.TRANS, 302,
                Collections.singletonList("erome_version=opaque-trans; Max-Age=31536000; path=/; secure; httponly")));
        assertEquals("trans", EromePreference.applied(host.get()));
        String jar = CookieManager.getInstance().getCookie("https://www.erome.com/");
        assertTrue(jar.contains("erome_version=opaque-trans"));
        EromePreference.set(host.get(), EromePreference.Choice.ALL);
        assertEquals("", EromePreference.applied(host.get()));
        assertFalse(new EromeRepository().acceptPreference(host.get(), EromePreference.Choice.ALL, 403,
                Collections.singletonList("erome_version=nope")));
        assertEquals("", EromePreference.applied(host.get()));
    }

    @Test public void spotlightKeepsTheChoiceOnEromeOnly() {
        var host = Robolectric.buildActivity(Activity.class).setup();
        SearchPanel panel = new SearchPanel(host.get(), new Intent().putExtra("scope", "erome"), true, () -> {});
        panel.create(null);
        try {
            View straight = find(panel.view, "Erome preference Straight");
            assertTrue(straight != null);
            straight.performClick();
            assertEquals(EromePreference.Choice.STRAIGHT, EromePreference.get(host.get()));
            find(panel.view, "Shows search").performClick();
            assertNull(find(panel.view, "Erome preference Gay"));
            assertNull(find(panel.view, "Erome content settings"));
            assertTrue(((android.widget.TextView) find(panel.view, "Erome search"))
                    .getCompoundDrawablesRelative()[2] != null);
            assertNull(((android.widget.TextView) find(panel.view, "Shows search"))
                    .getCompoundDrawablesRelative()[2]);
            find(panel.view, "OnlyFap search").performClick();
            assertTrue(find(panel.view, "OnlyFap source All") != null);
            assertTrue(find(panel.view, "OnlyFap source Pawchive") != null);
            assertNull(find(panel.view, "OnlyHaven content settings"));
            assertTrue(((android.widget.TextView) find(panel.view, "OnlyFap source OnlyHaven"))
                    .getCompoundDrawablesRelative()[2] != null);
            assertNull(((android.widget.TextView) find(panel.view, "OnlyFap source Pawchive"))
                    .getCompoundDrawablesRelative()[2]);
            find(panel.view, "OnlyFap source All").performClick();
            assertNull(find(panel.view, "OnlyHaven preference Trans"));
            find(panel.view, "OnlyFap source OnlyHaven").performClick();
            View trans = find(panel.view, "OnlyHaven preference Trans");
            assertTrue(trans != null);
            trans.performClick();
            assertEquals(ContentPreference.TRANS, SearchProviderControls.savedCategory(host.get()));
            find(panel.view, "OnlyFap source Pawchive").performClick();
            assertNull(find(panel.view, "OnlyHaven preference Trans"));
            assertEquals(ContentPreference.ALL, SearchProviderControls.savedCategory(host.get()));
            find(panel.view, "OnlyFap source OnlyHaven").performClick();
            assertTrue(find(panel.view, "OnlyHaven preference Trans").isSelected());
            assertEquals(ContentPreference.TRANS, SearchProviderControls.savedCategory(host.get()));
            assertNull(find(panel.view, "Search filters: All"));
            assertEquals(EromePreference.Choice.STRAIGHT, EromePreference.get(host.get()));
        } finally {
            panel.close();
        }
    }

    private static View find(View root, String description) {
        if (root.getContentDescription() != null && description.contentEquals(root.getContentDescription())) return root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }
}
