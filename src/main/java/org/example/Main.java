package org.example;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.Cookie;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Обходит весь сайт, делает скриншоты страниц (viewport 1920x1080),
 * перед скриншотом:
 * - нажимает «Принять всё» в cookie-плашке (если есть),
 * - при открытой site-panel: если есть выбор типа сайта — «Расширенный», иначе шаг пропускается; затем закрывает панель,
 * - повторно закрывает cookie после скролла; перед скриншотом пишет в лог состояние панели.
 */
public class Main {

    private static final int COOKIE_PANEL_HIDE_TIMEOUT_MS = 10_000;
    /** Панель {@code .cookie-panel--hidden}: transition transform 1,0 s в CSS шаблона — запас перед скриншотом. */
    private static final int COOKIE_PANEL_TRANSITION_MS = 1_000;
    /** Панель иногда появляется только после скролла — ждём кнопку перед вторым закрытием. */
    private static final int COOKIE_PANEL_ACCEPT_LATE_TIMEOUT_MS = 6_000;

    /** «Accept all» по позиции в DOM (как в DevTools); хрупко, если меняется порядок div. */
    private static final String COOKIE_ACCEPT_BUTTON_XPATH = "xpath=/html/body/div[3]/form/div[2]/button[1]";

    /**
     * См. комментарий в {@code ScreenshotComparisonTest}: скрытая панель — часто только {@code <template>}, без узла {@code .cookie-panel} в документе.
     */
    private static final String JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT =
            "() => {\n"
                    + "  function cookiePanelBlocks(el) {\n"
                    + "    if (!el) return false;\n"
                    + "    if (el.classList.contains('cookie-panel--hidden')) return false;\n"
                    + "    const s = getComputedStyle(el);\n"
                    + "    if (s.display === 'none' || s.visibility === 'hidden') return false;\n"
                    + "    const op = parseFloat(s.opacity);\n"
                    + "    if (!isNaN(op) && op <= 0.01) return false;\n"
                    + "    const r = el.getBoundingClientRect();\n"
                    + "    if (r.width < 1 || r.height < 1) return false;\n"
                    + "    return true;\n"
                    + "  }\n"
                    + "  const panels = document.querySelectorAll('.cookie-panel');\n"
                    + "  for (let i = 0; i < panels.length; i++) {\n"
                    + "    if (cookiePanelBlocks(panels[i])) return false;\n"
                    + "  }\n"
                    + "  return true;\n"
                    + "}";

    private static final String JS_DISMISS_ALL_COOKIE_PANELS =
            "() => {\n"
                    + "  function cookiePanelBlocks(el) {\n"
                    + "    if (!el) return false;\n"
                    + "    if (el.classList.contains('cookie-panel--hidden')) return false;\n"
                    + "    const s = getComputedStyle(el);\n"
                    + "    if (s.display === 'none' || s.visibility === 'hidden') return false;\n"
                    + "    const op = parseFloat(s.opacity);\n"
                    + "    if (!isNaN(op) && op <= 0.01) return false;\n"
                    + "    const r = el.getBoundingClientRect();\n"
                    + "    if (r.width < 1 || r.height < 1) return false;\n"
                    + "    return true;\n"
                    + "  }\n"
                    + "  const panels = document.querySelectorAll('.cookie-panel');\n"
                    + "  let clicked = false;\n"
                    + "  for (let i = 0; i < panels.length; i++) {\n"
                    + "    const panel = panels[i];\n"
                    + "    if (!cookiePanelBlocks(panel)) continue;\n"
                    + "    const btn = panel.querySelector('button.cookie-panel__button--accept');\n"
                    + "    if (btn) { btn.click(); clicked = true; }\n"
                    + "  }\n"
                    + "  if (!clicked) {\n"
                    + "    const fallbackButtons = Array.from(document.querySelectorAll('button'))\n"
                    + "      .filter(b => /accept all cookies|necessary cookies only|принять все|принять необходимые/i.test((b.textContent || '').trim()));\n"
                    + "    fallbackButtons.forEach(b => { try { b.click(); clicked = true; } catch (e) {} });\n"
                    + "  }\n"
                    + "  if (!clicked && typeof CookieAgreement !== 'undefined'\n"
                    + "      && CookieAgreement.panelContainer\n"
                    + "      && typeof CookieAgreement.handleSelectAll === 'function') {\n"
                    + "    try { CookieAgreement.handleSelectAll(); clicked = true; } catch (e) {}\n"
                    + "  }\n"
                    + "  if (!clicked) {\n"
                    + "    try {\n"
                    + "      document.cookie = 'cookie_panel=closed; path=/; SameSite=Lax';\n"
                    + "      document.cookie = 'performance_cookies=true; path=/; SameSite=Lax';\n"
                    + "      document.cookie = 'functional_cookies=true; path=/; SameSite=Lax';\n"
                    + "      document.cookie = 'targeting_cookies=true; path=/; SameSite=Lax';\n"
                    + "    } catch (e) {}\n"
                    + "    document.querySelectorAll('.cookie-panel').forEach(p => p.classList.add('cookie-panel--hidden'));\n"
                    + "  }\n"
                    + "}";

    private final Playwright playwright;
    private final Browser browser;
    private final BrowserContext context;
    private final Page page;

    private final String baseDomain;
    private final Set<String> visited = new HashSet<>();
    private final Queue<String> queue = new ArrayDeque<>();
    private final File outputDir;
    /** Пары (URL страницы, имя файла без .png) — выводятся после обхода для вставки в PAGES_TO_CHECK. */
    private final List<String[]> screenshotList = new ArrayList<>();

    public Main(String startUrl, String outputDirPath) throws URISyntaxException {
        this.playwright = Playwright.create();
        this.browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(true)
        );
        this.context = browser.newContext(
                new Browser.NewContextOptions()
                        .setViewportSize(1920, 1080) // ширина 1920
        );
        this.page = context.newPage();

        URI uri = new URI(startUrl);
        seedTravellineCookieConsent(uri);
        this.baseDomain = uri.getScheme() + "://" + uri.getHost();

        this.queue.add(startUrl);

        this.outputDir = new File(outputDirPath);
        if (!this.outputDir.exists()) {
            this.outputDir.mkdirs();
        }
    }

    public void crawl() {
        try {
            while (!queue.isEmpty()) {
                String url = queue.poll();
                if (url == null || visited.contains(url)) continue;
                visited.add(url);

                System.out.println("Обработка: " + url);

                try {
                    page.navigate(url, new Page.NavigateOptions()
                            .setWaitUntil(WaitUntilState.NETWORKIDLE));

                    // Небольшая задержка на рендер
                    page.waitForTimeout(1000);

                    String pageSource = page.content();
                    Document doc = Jsoup.parse(pageSource, url);

                    String h1Text = extractH1(doc);
                    if (h1Text == null || h1Text.isBlank()) {
                        h1Text = "no-h1";
                    }
                    String fileName = buildUniqueFileName(h1Text);

                    takeScreenshot(url, fileName);

                    String nameWithoutExt = fileName.replaceFirst("\\.png$", "");
                    screenshotList.add(new String[]{url, nameWithoutExt});

                    collectLinks(doc, url);

                } catch (Exception e) {
                    System.err.println("Ошибка при обработке " + url + ": " + e.getMessage());
                }
            }

            for (int i = 0; i < screenshotList.size(); i++) {
                String[] pair = screenshotList.get(i);
                String line = "new String[]{\"" + pair[0] + "\", \"" + pair[1] + "\"}";
                if (i < screenshotList.size() - 1) {
                    line += ",";
                }
                System.out.println(line);
            }
        } finally {
            try {
                context.close();
            } catch (Exception ignored) {
            }
            try {
                browser.close();
            } catch (Exception ignored) {
            }
            try {
                playwright.close();
            } catch (Exception ignored) {
            }
        }
    }

    private String extractH1(Document doc) {
        Element h1 = doc.selectFirst("h1");
        return h1 != null ? h1.text().trim() : null;
    }

    private String buildUniqueFileName(String h1Text) {
        String baseName = h1Text
                .replaceAll("[\\\\/:*?\"<>|]", " ")
                .replaceAll("\\s+", " ")
                .trim();

        if (baseName.isEmpty()) {
            baseName = "page";
        }

        String candidate = baseName + ".png";
        int counter = 1;
        while (new File(outputDir, candidate).exists()) {
            candidate = baseName + " (" + counter++ + ").png";
        }
        return candidate;
    }

    private void takeScreenshot(String pageUrl, String fileName) throws IOException {
        Path cookieDefectPath = Paths.get(outputDir.getAbsolutePath(), fileName.replace(".png", "_cookie_defect.png"));

        // 0) Дожидаемся полной загрузки страницы и сразу закрываем cookie-баннер
        waitForPageFullyLoaded();
        acceptCookiesIfPresent(2_000, pageUrl, cookieDefectPath);

        // 1) Боковая site-panel: сначала тип сайта «Расширенный», затем закрытие
        prepareTlPanelExtendedThenClose();

        // 1) Ждём 5 секунд перед началом скролла
        page.waitForTimeout(5000);

        // 2) Плавно скроллим страницу вниз, чтобы подгрузить ленивый контент
        page.evaluate(
                "async () => {" +
                        "  const delay = ms => new Promise(r => setTimeout(r, ms));" +
                        "  const height = window.innerHeight;" +
                        "  let total = document.body.scrollHeight || document.documentElement.scrollHeight;" +
                        "  let position = 0;" +
                        "  while (position + height < total) {" +
                        "    position += height * 0.8;" +
                        "    window.scrollTo(0, position);" +
                        "    await delay(300);" +
                        "    total = document.body.scrollHeight || document.documentElement.scrollHeight;" +
                        "  }" +
                        "  await delay(800);" +
                        "  window.scrollTo(0, total);" +
                        "  await delay(800);" +
                        "}"
        );
        try {
            page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(15_000));
        } catch (Exception ignored) {
        }

        // 3) Возвращаемся в начало страницы
        page.evaluate("window.scrollTo(0, 0);");

        // 3b) Панель может появиться после скролла — закрываем снова перед скриншотом
        acceptCookiesIfPresent(COOKIE_PANEL_ACCEPT_LATE_TIMEOUT_MS, pageUrl, cookieDefectPath);
        logCookiePanelBeforeScreenshot(pageUrl);

        // 4) Делаем скриншот всей страницы
        Path path = Paths.get(outputDir.getAbsolutePath(), fileName);
        page.screenshot(new Page.ScreenshotOptions()
                .setPath(path)
                .setFullPage(true));
        System.out.println("Сохранен скриншот: " + path.toAbsolutePath());
    }

    /**
     * @param maxWaitForAcceptButtonMs 0 — только если кнопка уже видна; &gt; 0 — ждать появления (после скролла).
     */
    private void acceptCookiesIfPresent(int maxWaitForAcceptButtonMs, String pageUrl, Path cookieDefectPath) throws IOException {
        try {
            Locator accept = page.locator(
                    ".cookie-panel:not(.cookie-panel--hidden) button.cookie-panel__button--accept"
            ).first();
            Locator xpathAccept = page.locator(COOKIE_ACCEPT_BUTTON_XPATH);

            if (maxWaitForAcceptButtonMs > 0) {
                try {
                    accept.waitFor(new Locator.WaitForOptions()
                            .setState(WaitForSelectorState.VISIBLE)
                            .setTimeout(maxWaitForAcceptButtonMs));
                } catch (PlaywrightException e) {
                    try {
                        xpathAccept.waitFor(new Locator.WaitForOptions()
                                .setState(WaitForSelectorState.VISIBLE)
                                .setTimeout(maxWaitForAcceptButtonMs));
                    } catch (PlaywrightException e2) {
                        ensureCookieBannerNotBlockingOrFail(pageUrl, cookieDefectPath);
                        return;
                    }
                }
            } else {
                boolean byClass = accept.count() > 0 && accept.isVisible();
                boolean byXpath = xpathAccept.count() > 0;
                if (!byClass && !byXpath) {
                    ensureCookieBannerNotBlockingOrFail(pageUrl, cookieDefectPath);
                    return;
                }
            }

            boolean classVisible = accept.count() > 0 && accept.isVisible();
            if (classVisible) {
                accept.scrollIntoViewIfNeeded();
            } else if (xpathAccept.count() > 0) {
                xpathAccept.first().scrollIntoViewIfNeeded();
            }

            if (!classVisible && xpathAccept.count() > 0) {
                try {
                    xpathAccept.first().click(new Locator.ClickOptions().setForce(true));
                } catch (Exception ignored) {
                }
            }

            dismissCookiePanelViaDom();
            try {
                waitForCookiePanelDismissed();
            } catch (PlaywrightException first) {
                accept.click(new Locator.ClickOptions().setForce(true));
                try {
                    waitForCookiePanelDismissed();
                } catch (PlaywrightException second) {
                    captureDefectScreenshot(cookieDefectPath);
                    throw new IllegalStateException("Дефект cookie-баннера: панель не закрывается и мешает проверке. Скриншот: "
                            + cookieDefectPath.toAbsolutePath(), second);
                }
            }

            page.waitForTimeout(COOKIE_PANEL_TRANSITION_MS);
            ensureCookieBannerNotBlockingOrFail(pageUrl, cookieDefectPath);
        } catch (Exception e) {
            if (e instanceof IOException) {
                throw (IOException) e;
            }
            throw new IllegalStateException("Cookie-панель: не удалось корректно закрыть баннер на " + pageUrl + ": "
                    + e.getMessage(), e);
        }
    }

    /**
     * TravelLine cookie-agreement.js: при {@code cookie_panel=closed} панель не вставляется в DOM.
     * Имена и значения — из vendor/cookie-agreement.js (setCookie / handleSelectAll).
     * <p>Домен задаётся как родительский ({@code .travelline-web.ru}), иначе после редиректа на другой
     * поддомен host-only cookie с исходного URL не приходит и баннер снова показывается.</p>
     */
    private void seedTravellineCookieConsent(URI pageUri) {
        try {
            String host = pageUri.getHost();
            if (host == null
                    || !(host.contains("travelline-web.com") || host.contains("travelline-web.ru"))) {
                return;
            }
            String parentDomain = host.contains("travelline-web.ru") ? ".travelline-web.ru" : ".travelline-web.com";
            List<Cookie> cookies = new ArrayList<>();
            String[][] pairs = {
                    {"cookie_panel", "closed"},
                    {"performance_cookies", "true"},
                    {"functional_cookies", "true"},
                    {"targeting_cookies", "true"}
            };
            for (String[] p : pairs) {
                Cookie c = new Cookie(p[0], p[1]);
                c.domain = parentDomain;
                c.path = "/";
                cookies.add(c);
            }
            context.addCookies(cookies);
        } catch (Exception ignored) {
        }
    }

    private void dismissCookiePanelViaDom() {
        page.evaluate(JS_DISMISS_ALL_COOKIE_PANELS);
    }

    private void waitForCookiePanelDismissed() {
        page.waitForFunction(
                JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT,
                null,
                new Page.WaitForFunctionOptions().setTimeout(COOKIE_PANEL_HIDE_TIMEOUT_MS));
    }

    private void logCookiePanelBeforeScreenshot(String pageUrl) {
        try {
            Object ok = page.evaluate(JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT);
            if (Boolean.TRUE.equals(ok)) {
                System.out.println("Все .cookie-панели скрыты или отсутствуют, скриншот: " + pageUrl);
            } else {
                System.out.println("Предупреждение: видимый .cookie-panel перед скриншотом: " + pageUrl);
            }
        } catch (Exception e) {
            System.err.println("Cookie-панель: не удалось проверить перед скриншотом: " + e.getMessage());
        }
    }

    private void waitForPageFullyLoaded() {
        page.waitForLoadState(LoadState.DOMCONTENTLOADED, new Page.WaitForLoadStateOptions().setTimeout(30_000));
        page.waitForLoadState(LoadState.LOAD, new Page.WaitForLoadStateOptions().setTimeout(30_000));
        page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(30_000));
        page.evaluate(
                "async () => {" +
                        "  if (document.fonts && document.fonts.ready) {" +
                        "    try { await document.fonts.ready; } catch (e) {}" +
                        "  }" +
                        "  const images = Array.from(document.images || []);" +
                        "  await Promise.all(images.map(img => {" +
                        "    if (img.complete) return Promise.resolve();" +
                        "    if (typeof img.decode === 'function') return img.decode().catch(() => {});" +
                        "    return new Promise(resolve => {" +
                        "      img.addEventListener('load', resolve, { once: true });" +
                        "      img.addEventListener('error', resolve, { once: true });" +
                        "    });" +
                        "  }));" +
                        "}"
        );
    }

    private void ensureCookieBannerNotBlockingOrFail(String pageUrl, Path cookieDefectPath) throws IOException {
        Object ok = page.evaluate(JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT);
        if (Boolean.TRUE.equals(ok)) {
            return;
        }
        captureDefectScreenshot(cookieDefectPath);
        throw new IllegalStateException("Дефект cookie-баннера: плашка перекрывает контент, не закрывается или возвращается на "
                + pageUrl + ". Скриншот: " + cookieDefectPath.toAbsolutePath());
    }

    private void captureDefectScreenshot(Path defectPath) throws IOException {
        page.screenshot(new Page.ScreenshotOptions().setPath(defectPath).setFullPage(true));
    }

    private static final String SITE_PANEL_OPENED =
            "#site-panel.site-panel--opened, .site-panel.site-panel--opened, .tl-panel.tl-panel--opened";
    private static final String SITE_PANEL_CLOSE_BTN =
            "button[aria-label='Закрыть панель'], button[title='Закрыть панель'], button:has-text('Закрыть панель')";

    /**
     * Открытая site-panel: если в форме есть UI выбора типа сайта — выбираем «Расширенный» (пока не выбран);
     * если такого блока нет — шаг выбора пропускается. Затем панель закрывается.
     */
    private void prepareTlPanelExtendedThenClose() {
        try {
            page.waitForTimeout(2000);
            Locator panelOpened = page.locator(SITE_PANEL_OPENED);
            if (panelOpened.count() == 0) {
                return;
            }

            Locator siteFilter = page.locator(".site-panel__filter--site");
            if (siteFilter.count() > 0) {
                prepareSitePanelExtendedThenClose(siteFilter);
                return;
            }

            Locator header = page.locator("xpath=//*[@id=\"tl-panel-form\"]/div[1]/div[3]");
            Locator extendedBtn = page.locator(
                    "xpath=//*[@id=\"tl-panel-form\"]/div[1]/div[3]//button[2]"
            );

            if (extendedBtn.count() > 0 && isExtendedSiteTypeActive(extendedBtn.first())) {
                closeTlPanelIfOpened();
                return;
            }

            if (header.count() == 0) {
                closeTlPanelIfOpened();
                return;
            }

            header.first().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(500);
            if (extendedBtn.count() > 0 && !isExtendedSiteTypeActive(extendedBtn.first())) {
                extendedBtn.first().click(new Locator.ClickOptions().setForce(true));
                page.waitForTimeout(3000);
            }
            closeTlPanelIfOpened();
        } catch (Exception e) {
            System.err.println("site-panel: ошибка при работе с панелью: " + e.getMessage());
            closeTlPanelIfOpened();
        }
    }

    private void prepareSitePanelExtendedThenClose(Locator siteFilter) {
        Locator extendedBtn = siteFilter.locator(
                "button.site-panel__button[aria-label='Расширенный'], button:has-text('Расширенный')"
        );

        if (extendedBtn.count() > 0 && isExtendedSiteTypeActive(extendedBtn.first())) {
            closeTlPanelIfOpened();
            return;
        }

        Locator header = siteFilter.locator(".site-panel__filter-header");
        if (header.count() == 0) {
            closeTlPanelIfOpened();
            return;
        }

        String filterClass = siteFilter.first().getAttribute("class");
        if (filterClass == null || !filterClass.contains("site-panel__filter--opened")) {
            header.first().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(500);
        }

        if (extendedBtn.count() > 0 && !isExtendedSiteTypeActive(extendedBtn.first())) {
            extendedBtn.first().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(3000);
        }
        closeTlPanelIfOpened();
    }

    private boolean isExtendedSiteTypeActive(Locator extendedBtn) {
        if ("true".equals(extendedBtn.getAttribute("aria-pressed"))) {
            return true;
        }
        String className = extendedBtn.getAttribute("class");
        return className != null && className.contains("site-panel__button--active");
    }

    private void closeTlPanelIfOpened() {
        try {
            Locator panelOpened = page.locator(SITE_PANEL_OPENED);
            if (panelOpened.count() == 0) {
                Locator closeToggle = page.locator(SITE_PANEL_CLOSE_BTN);
                if (closeToggle.count() > 0 && closeToggle.first().isVisible()) {
                    closeToggle.first().click(new Locator.ClickOptions().setForce(true));
                    page.waitForTimeout(350);
                }
                return;
            }
            Locator closeBtn = panelOpened.first().locator(
                    "button.site-panel__control--close, button.tl-panel__control.tl-panel__control--close"
            );
            if (closeBtn.count() > 0) {
                closeBtn.first().click(new Locator.ClickOptions().setForce(true));
                page.waitForTimeout(500);
            } else {
                Locator closeToggle = page.locator(SITE_PANEL_CLOSE_BTN);
                if (closeToggle.count() > 0 && closeToggle.first().isVisible()) {
                    closeToggle.first().click(new Locator.ClickOptions().setForce(true));
                    page.waitForTimeout(350);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void collectLinks(Document doc, String currentUrl) throws URISyntaxException {
        Elements links = doc.select("a[href]");
        for (Element link : links) {
            String href = link.attr("href").trim();
            if (href.isEmpty() || href.startsWith("javascript:") || href.startsWith("#")) {
                continue;
            }

            String absUrl = link.attr("abs:href");
            if (absUrl.isEmpty()) {
                absUrl = resolveUrl(currentUrl, href);
            }

            if (absUrl == null) continue;

            // Пропускаем все URL, которые содержат /upload/ или /booking/
            if (absUrl.contains("/upload/") || absUrl.contains("/booking/")) {
                continue;
            }

            if (absUrl.startsWith(baseDomain) && !visited.contains(absUrl)) {
                queue.add(absUrl);
            }
        }
    }

    private String resolveUrl(String base, String relative) {
        try {
            URI baseUri = new URI(base);
            URI resolved = baseUri.resolve(relative);
            return resolved.toString();
        } catch (URISyntaxException e) {
            return null;
        }
    }

    public static void main(String[] args) throws Exception {
        String startUrl = args.length > 0 ? args[0] : "https://start7.travelline-web.com/";
        String outputDir = args.length > 1 ? args[1] : "screenshots";

        Main crawler = new Main(startUrl, outputDir);
        crawler.crawl();
    }
}
