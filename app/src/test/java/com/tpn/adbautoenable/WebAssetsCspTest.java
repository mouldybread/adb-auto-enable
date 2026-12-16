package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The Content-Security-Policy does not allow inline code, so the pages must not contain any:
 * no inline script, no event handler attribute, no style attribute and no style block.
 */
public class WebAssetsCspTest {
    private static final String WEB = "src/main/assets/web/";
    private static final String WEB_SERVER = "src/main/java/com/tpn/adbautoenable/WebServer.java";
    private static final String[] PAGES = {"index.html", "login.html"};
    private static final int FLAGS = Pattern.CASE_INSENSITIVE;
    private static final Pattern INLINE_SCRIPT =
            Pattern.compile("<script(?![^>]*\\bsrc\\s*=)[^>]*>", FLAGS);
    private static final Pattern EVENT_HANDLER = Pattern.compile("<[^>]*\\son[a-z]+\\s*=", FLAGS);
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile("<[^>]*\\sstyle\\s*=", FLAGS);
    private static final Pattern STYLE_BLOCK = Pattern.compile("<style[\\s>]", FLAGS);
    private static final Pattern ACTION = Pattern.compile("data-action=\"(\\w+)\"");

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) {
            found++;
        }
        return found;
    }

    @Test public void pagesHaveNoInlineCode() throws IOException {
        for (String page : PAGES) {
            String html = read(WEB + page);
            assertFalse(page + " has an inline script", INLINE_SCRIPT.matcher(html).find());
            assertFalse(page + " has an event handler attribute", EVENT_HANDLER.matcher(html).find());
            assertFalse(page + " has a style attribute", STYLE_ATTRIBUTE.matcher(html).find());
            assertFalse(page + " has a style block", STYLE_BLOCK.matcher(html).find());
        }
    }

    @Test public void bothPagesLoadTheSharedThemeScript() throws IOException {
        for (String page : PAGES) {
            assertTrue(page, read(WEB + page).contains("<script src=\"/theme.js\"></script>"));
        }
    }

    @Test public void everyButtonActionHasAHandlerInAppJs() throws IOException {
        String js = read(WEB + "app.js");
        Matcher actions = ACTION.matcher(read(WEB + "index.html"));
        int found = 0;
        while (actions.find()) {
            found++;
            String name = actions.group(1);
            assertTrue("no ACTIONS entry for " + name,
                    Pattern.compile("(?m)^\\s+" + name + ":\\s").matcher(js).find());
        }
        assertTrue("index.html has no data-action buttons", found > 0);
    }

    @Test public void theThemeScriptIsServedWithoutTheAccessCode() throws IOException {
        assertTrue(read(WEB_SERVER).contains("\"/theme.js\""));
    }

    @Test public void thePolicyDoesNotAllowInlineCode() throws IOException {
        String source = read(WEB_SERVER);
        assertFalse(source.contains("unsafe-inline"));
        assertFalse(source.contains("unsafe-eval"));
    }

    @Test public void theEsphomeButtonSitsNextToTheThemeButton() throws IOException {
        String html = read(WEB + "index.html");
        int theme = html.indexOf("id=\"theme-toggle\"");
        int esphome = html.indexOf("id=\"esphome-toggle\"");
        assertTrue("no theme button", theme >= 0);
        assertTrue("no ESPHome button after the theme button", esphome > theme);
        assertTrue("the ESPHome button is not the next button",
                html.indexOf("<button", theme + 1) == html.lastIndexOf("<button", esphome));
    }

    @Test public void theEsphomeBoxIsHiddenAndAboveTheLogs() throws IOException {
        String html = read(WEB + "index.html");
        int box = html.indexOf("<div class=\"card hidden\" id=\"esphome-card\">");
        int logs = html.indexOf("id=\"logs-card\"");
        assertTrue("no hidden ESPHome box", box >= 0);
        assertTrue("the ESPHome box is not above the logs", box < logs);
    }

    @Test public void theMainPageLoadsTheEsphomeScriptAfterTheAppScript() throws IOException {
        String html = read(WEB + "index.html");
        int app = html.indexOf("<script src=\"/app.js\"></script>");
        int esphome = html.indexOf("<script src=\"/esphome.js\"></script>");
        assertTrue(app >= 0);
        assertTrue(esphome > app);
    }

    @Test public void theEsphomeScriptIsServedOnlyAfterLogin() throws IOException {
        String source = read(WEB_SERVER);
        assertEquals("the script must be refused without a session, and served", 2,
                count(source, "\"/esphome.js\""));
        assertTrue(source.indexOf("serveAsset(\"web/esphome.js\"") > source.indexOf("authenticate(session)"));
    }

    @Test public void everyEsphomeRouteIsListed() throws IOException {
        String source = read(WEB_SERVER);
        for (String route : new String[] {"/api/esphome/status", "/api/esphome/settings",
                "/api/esphome/key", "/api/esphome/regenerate-key"}) {
            assertTrue(route, source.contains("case \"" + route + "\":"));
        }
    }

    @Test public void theEsphomeScriptKeepsTheKeyOutOfStorage() throws IOException {
        String js = read(WEB + "esphome.js");
        assertFalse(js.contains("sessionStorage"));
        assertEquals("only the open state may be stored", 1, count(js, "setItem("));
        assertTrue(js.contains("setItem(OPEN_KEY"));
    }
}
