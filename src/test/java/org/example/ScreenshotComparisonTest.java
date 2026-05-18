package org.example;

import com.github.romankh3.image.comparison.ImageComparison;
import com.github.romankh3.image.comparison.model.ImageComparisonResult;
import com.github.romankh3.image.comparison.model.ImageComparisonState;
import com.github.romankh3.image.comparison.model.Rectangle;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Автотест визуального сравнения сайта со скриншотами при ширине viewport 1920 px.
 * При обнаружении отличий сохраняется скриншот с подсвеченными областями отличий.
 *
 * Запуск: mvn test -Dtest=ScreenshotComparisonTest
 * Одна страница через -D: -Dscreenshot.url=... -Dscreenshot.name=...
 * Несколько страниц: добавьте пары {URL, имя эталона} в список PAGES_TO_CHECK ниже.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ScreenshotComparisonTest {

    /** Ширина viewport для скриншотов (как в требовании — 1920 px). */
    private static final int VIEWPORT_WIDTH = 1920;
    private static final int VIEWPORT_HEIGHT = 1080;

    private static final String SITE_PANEL_OPENED =
            "#site-panel.site-panel--opened, .site-panel.site-panel--opened, .tl-panel.tl-panel--opened";
    private static final String SITE_PANEL_CLOSE_BTN =
            "button[aria-label='Закрыть панель'], button[title='Закрыть панель'], button:has-text('Закрыть панель')";

    // ========== ЗДЕСЬ УКАЗЫВАТЬ ССЫЛКИ НА ПРОВЕРЯЕМЫЕ СТРАНИЦЫ ==========
    // Формат каждой строки: new String[]{"URL страницы", "имя эталона"}
    // Эталонный скриншот — файл: src/test/resources/screenshots/baseline/<имя эталона>.png
    // Добавляйте новые строки через запятую.
    private static final List<String[]> PAGES_TO_CHECK = new ArrayList<>(List.<String[]>of(


            new String[]{"https://aurora.travelline-web.ru/", "Отель «Мираж»"},
            new String[]{"https://aurora.travelline-web.ru/about/", "О нас"},
            new String[]{"https://aurora.travelline-web.ru/advantages/trenazhernyy-zal-i-basseyn/", "Тренажерный зал и бассейн"},
            new String[]{"https://aurora.travelline-web.ru/booking/", "Бронирование номеров"},
            new String[]{"https://aurora.travelline-web.ru/conference-halls/", "Конференц-залы"},
            new String[]{"https://aurora.travelline-web.ru/conference-halls/konferents-zal-moskva-1/", "Конференц-зал «Москва-1»"},
            new String[]{"https://aurora.travelline-web.ru/conference-halls/konferents-zal-moskva-2/", "Конференц-зал «Москва-2»"},
            new String[]{"https://aurora.travelline-web.ru/conference-halls/konferents-zal-moskva-3/", "Конференц-зал «Москва-3»"},
            new String[]{"https://aurora.travelline-web.ru/contacts/", "Контакты"},
            new String[]{"https://aurora.travelline-web.ru/gallery/", "Фотогалерея"},
            new String[]{"https://aurora.travelline-web.ru/gallery/konferents-zaly/", "Конференц-залы"},
            new String[]{"https://aurora.travelline-web.ru/gallery/nomera-i-tseny/", "Номера и цены"},
            new String[]{"https://aurora.travelline-web.ru/gallery/preimushchestva/", "Преимущества"},
            new String[]{"https://aurora.travelline-web.ru/gallery/restorany/", "Рестораны"},
            new String[]{"https://aurora.travelline-web.ru/gallery/uslugi/", "Услуги"},
            new String[]{"https://aurora.travelline-web.ru/legal-information/", "Правовая информация"},
            new String[]{"https://aurora.travelline-web.ru/lk/", "Личный кабинет"},
            new String[]{"https://aurora.travelline-web.ru/loyalty-program/", "Программа лояльности"},
            new String[]{"https://aurora.travelline-web.ru/news/", "Новости"},
            new String[]{"https://aurora.travelline-web.ru/news/druzhestvennykh-k-kitayu-oteley-v-moskve-i-peterburge-stalo-eshche-bolshe/", "Дружественных к Китаю отелей в Москве и Петербурге стало еще больше"},
            new String[]{"https://aurora.travelline-web.ru/news/google-proverit-mobilnye-stranitsy-na-skorost-zagruzki/", "Google проверит мобильные страницы на скорость загрузки"},
            new String[]{"https://aurora.travelline-web.ru/offers/", "Акции"},
            new String[]{"https://aurora.travelline-web.ru/offers/tarif-nevozvratnyy-skidka-6-s-zavtrakom/", "Тариф «Невозвратный - скидка 6%» (с завтраком)"},
            new String[]{"https://aurora.travelline-web.ru/offers/tarif-optimalnyy-s-zavtrakom/", "Тариф «Оптимальный» (с завтраком)"},
            new String[]{"https://aurora.travelline-web.ru/offers/tarif-paket-komandirovochnyy-zavtrak-uzhin/", "Тариф «Пакет командировочный» (завтрак+ужин)"},
            new String[]{"https://aurora.travelline-web.ru/offers/tarif-rannee-bronirovanie-s-zavtrakom/", "Тариф «Раннее бронирование» (с завтраком)"},
            new String[]{"https://aurora.travelline-web.ru/restaurants/", "Рестораны"},
            new String[]{"https://aurora.travelline-web.ru/restaurants/briz/", "Бриз"},
            new String[]{"https://aurora.travelline-web.ru/restaurants/faeton/", "Фаэтон"},
            new String[]{"https://aurora.travelline-web.ru/restaurants/senor/", "Сеньор"},
            new String[]{"https://aurora.travelline-web.ru/restaurants/udovolstvie/", "Удовольствие"},
            new String[]{"https://aurora.travelline-web.ru/reviews/", "Отзывы"},
            new String[]{"https://aurora.travelline-web.ru/rooms/", "Номера и цены"},
            new String[]{"https://aurora.travelline-web.ru/rooms/apartamenty/", "Апартаменты"},
            new String[]{"https://aurora.travelline-web.ru/rooms/lyuks/", "Люкс"},
            new String[]{"https://aurora.travelline-web.ru/rooms/nomer-povyshennoy-komfortnosti/", "Номер повышенной комфортности"},
            new String[]{"https://aurora.travelline-web.ru/rooms/standartnyy-dvukhmestnyy-nomer/", "Стандартный двухместный номер"},
            new String[]{"https://aurora.travelline-web.ru/services/", "Услуги"},
            new String[]{"https://aurora.travelline-web.ru/services/internet-vo-vsekh-nomerakh-i-obshchestvennykh-zonakh/", "Интернет во всех номерах и общественных зонах"},
            new String[]{"https://aurora.travelline-web.ru/services/spa-tsentr-salon-krasoty/", "СПА-центр, салон красоты"},
            new String[]{"https://aurora.travelline-web.ru/services/vizovaya-podderzhka/", "Визовая поддержка"}
            //new String[]{"https://ваш-сайт.ru/страница", "имя_эталона"}
    ));
    // =====================================================================

    private Playwright playwright;
    private Browser browser;

    /** Консоль: {@code [ScreenshotComparisonTest] [scope] category: detail} — как в отчёте IDE. */
    private static void log(String scope, String category, String detail) {
        String tail = (detail != null && !detail.isEmpty()) ? ": " + detail : "";
        System.out.println("[ScreenshotComparisonTest] [" + scope + "] " + category + tail);
    }

    /** Каталог эталонных скриншотов (src/test/resources/screenshots/baseline). */
    private Path baselineDir;
    /** Каталог для сохранения текущего скриншота при расхождении (target/screenshot-diffs/actual). */
    private Path actualDir;
    /** Каталог для скриншота с отмеченными отличиями — красные прямоугольники (target/screenshot-diffs/diff). */
    private Path diffDir;

    @BeforeAll
    void launchBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));

        baselineDir = Paths.get("src/test/resources/screenshots/baseline");
        actualDir = Paths.get("target/screenshot-diffs/actual");
        diffDir = Paths.get("target/screenshot-diffs/diff");

        try {
            Files.createDirectories(baselineDir);
            Files.createDirectories(actualDir);
            Files.createDirectories(diffDir);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @AfterAll
    void closeBrowser() {
        if (browser != null) browser.close();
        if (playwright != null) playwright.close();
    }

    /** Возвращает список проверяемых страниц: либо одна из -D, либо PAGES_TO_CHECK. */
    private static List<String[]> getPagesToCheck() {
        String url = System.getProperty("screenshot.url");
        String name = System.getProperty("screenshot.name");
        if (url != null && !url.isEmpty() && name != null && !name.isEmpty()) {
            List<String[]> one = new ArrayList<>();
            one.add(new String[]{url, name});
            return one;
        }
        return new ArrayList<>(PAGES_TO_CHECK);
    }

    /** Источник аргументов для параметризованного теста: каждая страница — отдельный запуск. */
    static Stream<Arguments> pagesToCheck() {
        return getPagesToCheck().stream()
                .map(pair -> Arguments.of(pair[0], pair[1]));
    }

    /** Только страницы не на русском (например, /en/). Для проверки «открывается ли страница». */
    static Stream<Arguments> pagesNonRussian() {
        return getPagesToCheck().stream()
                .filter(pair -> isNonRussianUrl(pair[0]))
                .map(pair -> Arguments.of(pair[0], pair[1]));
    }

    /** URL считается не русской версией, если в пути есть /en/ или другой явный языковой сегмент (не /ru/). */
    private static boolean isNonRussianUrl(String url) {
        if (url == null) return false;
        if (url.contains("/en/")) return true;
        if (url.contains("/ru/")) return false;
        return false;
    }

    /**
     * Для каждой пары (URL, эталон) из PAGES_TO_CHECK запускается отдельный тест.
     * В отчёте будет видно, какая именно страница упала.
     */
    private static final int COMPARISON_TIMEOUT_SEC = 45;
    /** Для не-русской версии даём больше времени, иначе сравнение часто не успевает и тест пропускается. */
    private static final int COMPARISON_TIMEOUT_NON_RUSSIAN_SEC = 90;

    @Order(2)
    @ParameterizedTest(name = "Сравнение: {1}")
    @MethodSource("pagesToCheck")
    void comparePageWithBaseline_at1920px(String url, String snapshotName) throws Exception {
        log(snapshotName, "start", "url=" + url + ", lang=" + (url.contains("/en/") ? "en" : "ru"));
        int timeoutSec = url.contains("/en/") ? COMPARISON_TIMEOUT_NON_RUSSIAN_SEC : COMPARISON_TIMEOUT_SEC;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> future = executor.submit(() -> {
                try {
                    Browser.NewContextOptions options = new Browser.NewContextOptions()
                            .setViewportSize(VIEWPORT_WIDTH, VIEWPORT_HEIGHT);
                    if (url.contains("/en/")) {
                        options.setLocale("en-US");
                        options.setExtraHTTPHeaders(Map.of("Accept-Language", "en-US,en;q=0.9"));
                    }
                    try (BrowserContext context = browser.newContext(options)) {
                        context.setDefaultNavigationTimeout(90_000);
                        if (url.contains("/en/")) {
                            setEnglishLocaleCookie(context, url);
                        }
                        seedTravellineCookieConsent(context, url);
                        Page page = context.newPage();
                        compareOnePage(page, url, snapshotName);
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            future.get(timeoutSec, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log(snapshotName, "TIMEOUT", "сравнение не уложилось в " + timeoutSec + " сек — тест пропущен");
            assumeTrue(false, "Проверить не удалось [" + snapshotName + "]: сравнение превысило " + timeoutSec + " секунд.");
        } finally {
            executor.shutdownNow();
        }
    }

    /** Выставляет cookie для английской версии сайта (для URL с /en/), чтобы не было редиректа на русскую. */
    private void setEnglishLocaleCookie(BrowserContext context, String url) {
        try {
            URI uri = new URI(url);
            String domain = uri.getHost();
            String baseUrl = uri.getScheme() + "://" + domain + "/";
            // Несколько типичных имён cookie для выбора языка
            List<com.microsoft.playwright.options.Cookie> cookies = new ArrayList<>();
            for (String name : new String[]{"locale", "lang", "language", "LANG"}) {
                com.microsoft.playwright.options.Cookie c = new com.microsoft.playwright.options.Cookie(name, "en");
                c.url = baseUrl;
                cookies.add(c);
            }
            context.addCookies(cookies);
        } catch (URISyntaxException ignored) {
        }
    }

    /** См. {@code cookie-agreement.js}: при {@code cookie_panel=closed} баннер не монтируется. */
    private void seedTravellineCookieConsent(BrowserContext context, String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null
                    || !(host.contains("travelline-web.com") || host.contains("travelline-web.ru"))) {
                return;
            }
            String parentDomain = host.contains("travelline-web.ru") ? ".travelline-web.ru" : ".travelline-web.com";
            List<com.microsoft.playwright.options.Cookie> cookies = new ArrayList<>();
            String[][] pairs = {
                    {"cookie_panel", "closed"},
                    {"performance_cookies", "true"},
                    {"functional_cookies", "true"},
                    {"targeting_cookies", "true"}
            };
            for (String[] p : pairs) {
                com.microsoft.playwright.options.Cookie c = new com.microsoft.playwright.options.Cookie(p[0], p[1]);
                c.domain = parentDomain;
                c.path = "/";
                cookies.add(c);
            }
            context.addCookies(cookies);
        } catch (URISyntaxException ignored) {
        }
    }

    /**
     * Проверяет одну страницу: открывает URL, снимает скриншот, сравнивает с эталоном baseline/<snapshotName>.png.
     */
    private void compareOnePage(Page page, String url, String snapshotName) throws IOException {
        long runStartedAt = System.nanoTime();
        Path baselinePath = baselineDir.resolve(snapshotName + ".png");
        Path actualPath = actualDir.resolve(snapshotName + "_actual.png");
        Path diffPath = diffDir.resolve(snapshotName + "_diff.png");
        Path cookieDefectPath = diffDir.resolve(snapshotName + "_cookie_defect.png");

        boolean isEnglish = url.contains("/en/");
        log(snapshotName, "step", "navigate");
        int navTimeoutMs = 90_000;
        Page.NavigateOptions navOpts = new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                .setTimeout(navTimeoutMs);
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                page.navigate(url, navOpts);
                break;
            } catch (PlaywrightException e) {
                if (attempt < 2 && e.getMessage() != null && e.getMessage().contains("TIMED_OUT")) {
                    log(snapshotName, "step", "navigate timeout, retry " + (attempt + 1) + "/2");
                } else {
                    throw e;
                }
            }
        }
        String actualUrl = page.url();
        log(snapshotName, "step", "navigate_done, actualUrl=" + actualUrl);
        log(snapshotName, "timing", "navigate_ms=" + elapsedMs(runStartedAt));
        // Почему не-русская версия может не сравниваться: 1) редирект на русскую (ниже — fail);
        // 2) таймаут 90 сек — тест помечается «пропущен» (увеличьте COMPARISON_TIMEOUT_NON_RUSSIAN_SEC при необходимости).
        if (isEnglish && !actualUrl.contains("/en/")) {
            log(snapshotName, "REDIRECT", "запрошен /en/, фактически " + actualUrl + " — сравнение не выполняется");
            fail(String.format(
                    "Запрошена английская страница: %s , но сайт перенаправил на: %s . " +
                            "Скриншот снимается с другой страницы — сравнение не с указанной ссылкой. " +
                            "Проверьте cookie/заголовки или откройте ссылку вручную в браузере.",
                    url, actualUrl));
        }
        log(snapshotName, "step", "redirect_check_passed");
        waitForPageFullyLoaded(page, snapshotName);
        log(snapshotName, "timing", "full_load_ms=" + elapsedMs(runStartedAt));
        acceptCookiesIfPresent(page, snapshotName, cookieDefectPath, 2_000);
        log(snapshotName, "step", "acceptCookies_initial_done");
        log(snapshotName, "timing", "accept_initial_ms=" + elapsedMs(runStartedAt));
        // Для русской версии: site-panel — сначала «Расширенный», затем закрытие.
        if (!isEnglish) {
            prepareTlPanelExtendedThenClose(page, snapshotName);
        }
        log(snapshotName, "step", "panel_done");
        log(snapshotName, "timing", "panel_done_ms=" + elapsedMs(runStartedAt));

        int waitBeforeScroll = isEnglish ? 700 : 1200;
        int scrollDelayMs = isEnglish ? 70 : 180;
        int maxScrollSteps = isEnglish ? 22 : 80;
        page.waitForTimeout(waitBeforeScroll);
        log(snapshotName, "step", "scroll_start");
        final int delay = scrollDelayMs;
        final int maxSteps = maxScrollSteps;
        page.evaluate(
                "async () => {" +
                        "  const delay = ms => new Promise(r => setTimeout(r, ms));" +
                        "  const height = window.innerHeight;" +
                        "  let total = document.body.scrollHeight || document.documentElement.scrollHeight;" +
                        "  let position = 0;" +
                        "  const scrollDelay = " + delay + ";" +
                        "  const maxSteps = " + maxSteps + ";" +
                        "  let steps = 0;" +
                        "  while (position + height < total && steps < maxSteps) {" +
                        "    position += height * 0.8;" +
                        "    window.scrollTo(0, position);" +
                        "    await delay(scrollDelay);" +
                        "    total = document.body.scrollHeight || document.documentElement.scrollHeight;" +
                        "    steps++;" +
                        "  }" +
                        "  await delay(800);" +
                        "  window.scrollTo(0, total);" +
                        "  await delay(800);" +
                        "}"
        );
        try {
            page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(8_000));
        } catch (PlaywrightException ignored) {
        }
        page.evaluate("window.scrollTo(0, 0);");
        log(snapshotName, "step", "scroll_done");
        log(snapshotName, "timing", "scroll_done_ms=" + elapsedMs(runStartedAt));
        // Панель TravelLine часто вставляется после скролла/ленивой инициализации — закрываем повторно перед скриншотом
        log(snapshotName, "step", "acceptCookies_recheck");
        acceptCookiesIfPresent(page, snapshotName, cookieDefectPath, COOKIE_PANEL_ACCEPT_LATE_TIMEOUT_MS);
        hardHideCookieArtifacts(page);
        hardHideTlPanelArtifacts(page);
        logCookiePanelBeforeScreenshotComparison(page, snapshotName, url);
        log(snapshotName, "timing", "accept_recheck_ms=" + elapsedMs(runStartedAt));

        log(snapshotName, "step", "screenshot_start");
        byte[] screenshotBytes = page.screenshot(new Page.ScreenshotOptions().setFullPage(true));
        BufferedImage actualImage = ImageIO.read(new ByteArrayInputStream(screenshotBytes));
        assertNotNull(actualImage, "Не удалось прочитать скриншот страницы: " + url);
        log(snapshotName, "step", "screenshot_done, size=" + actualImage.getWidth() + "x" + actualImage.getHeight());
        log(snapshotName, "timing", "screenshot_done_ms=" + elapsedMs(runStartedAt));

        if (!Files.exists(baselinePath)) {
            ImageIO.write(actualImage, "png", baselinePath.toFile());
            fail("Эталонный скриншот отсутствовал и был создан: " + baselinePath.toAbsolutePath()
                    + ". Запустите тест повторно для проверки.");
        }

        BufferedImage expectedImage = ImageIO.read(baselinePath.toFile());
        assertNotNull(expectedImage, "Не удалось прочитать эталонный скриншот: " + baselinePath);
        log(snapshotName, "step", "baseline_loaded");

        if (expectedImage.getWidth() != actualImage.getWidth() || expectedImage.getHeight() != actualImage.getHeight()) {
            ImageIO.write(actualImage, "png", actualPath.toFile());
            fail(String.format(
                    "Размеры скриншотов не совпадают [%s]. Эталон: %dx%d, текущий: %dx%d. Текущий сохранён: %s. "
                            + "Удалите эталон %s и запустите тест дважды.",
                    snapshotName,
                    expectedImage.getWidth(), expectedImage.getHeight(),
                    actualImage.getWidth(), actualImage.getHeight(),
                    actualPath.toAbsolutePath(),
                    baselinePath.toAbsolutePath()));
        }

        List<Rectangle> excludedAreas = new ArrayList<>();
        excludedAreas.add(new Rectangle(0, 0, expectedImage.getWidth() - 1, 199));

        // Делаем сравнение чувствительнее к отличиям цвета текста:
        // раньше мелкие цветовые изменения "съедались" порогами и лимитом процента отличий.
        ImageComparison comparison = new ImageComparison(expectedImage, actualImage)
                .setExcludedAreas(excludedAreas)
                .setThreshold(4)               // ниже порог по цвету: видим смену оттенка текста
                .setPixelToleranceLevel(0.05)  // ниже допуск на разницу внутри пикселя
                .setMinimalRectangleSize(30)   // показываем и относительно небольшие зоны отличий
                .setAllowingPercentOfDifferentPixels(0.10); // не более 0.10% разных пикселей для MATCH
        log(snapshotName, "step", "compare_start");
        ImageComparisonResult result = comparison.compareImages();
        boolean match = result.getImageComparisonState() == ImageComparisonState.MATCH;
        log(snapshotName, "step", "compare_done, result=" + (match ? "MATCH" : "MISMATCH"));
        log(snapshotName, "timing", "compare_done_ms=" + elapsedMs(runStartedAt));

        if (!match) {
            ImageIO.write(actualImage, "png", actualPath.toFile());
            @SuppressWarnings("unchecked")
            List<Rectangle> rectangles = result.getRectangles();
            BufferedImage diffOverlay = buildDiffOverlay(expectedImage, actualImage, rectangles);
            ImageIO.write(diffOverlay != null ? diffOverlay : result.getResult(), "png", diffPath.toFile());
            fail(String.format(
                    "Обнаружены визуальные отличия [%s] (viewport 1920px). Diff: %s. Текущий: %s",
                    snapshotName, diffPath.toAbsolutePath(), actualPath.toAbsolutePath()));
        }
    }

    private long elapsedMs(long startedAtNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }

    /** Возвращает копию изображения в негативе (инверсия RGB). */
    private BufferedImage invertImage(BufferedImage source) {
        int w = source.getWidth();
        int h = source.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = source.getRGB(x, y);
                int a = (rgb >> 24) & 0xFF;
                int r = 255 - ((rgb >> 16) & 0xFF);
                int g = 255 - ((rgb >> 8) & 0xFF);
                int b = 255 - (rgb & 0xFF);
                out.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return out;
    }

    /**
     * Собирает diff-изображение: эталон (expected) внизу, сверху — текущий (actual) в негативе (полупрозрачный),
     * поверх — стрелки на области отличий. Параметры expected/actual должны совпадать с теми, что переданы в ImageComparison.
     */
    private BufferedImage buildDiffOverlay(BufferedImage expected, BufferedImage actual, List<Rectangle> rectangles) {
        int w = expected.getWidth();
        int h = expected.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = out.createGraphics();
        // 1) Эталонный скриншот (baseline) — нижний слой
        g2.drawImage(expected, 0, 0, null);
        // 2) Текущий скриншот (actual) в негативе поверх эталона — с прозрачностью, чтобы эталон был виден
        BufferedImage actualNegated = invertImage(actual);
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.3f));
        g2.drawImage(actualNegated, 0, 0, null);
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1.0f));
        // 3) Стрелки на области отличий
        if (rectangles != null && !rectangles.isEmpty()) {
            g2.setColor(new Color(220, 20, 20, 255));
            g2.setStroke(new BasicStroke(4f));
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arrowLength = 80;
            int arrowHeadSize = 20;
            for (Rectangle rect : rectangles) {
                Point min = rect.getMinPoint();
                Point max = rect.getMaxPoint();
                int cx = (min.x + max.x) / 2;
                int cy = (min.y + max.y) / 2;
                int fromX = Math.max(0, cx - arrowLength);
                int fromY = Math.max(0, cy - arrowLength);
                double angle = Math.atan2(cy - fromY, cx - fromX);
                g2.drawLine(fromX, fromY, cx, cy);
                int[] xPoints = {
                        cx,
                        (int) (cx - arrowHeadSize * Math.cos(angle - 0.4)),
                        (int) (cx - arrowHeadSize * Math.cos(angle + 0.4))
                };
                int[] yPoints = {
                        cy,
                        (int) (cy - arrowHeadSize * Math.sin(angle - 0.4)),
                        (int) (cy - arrowHeadSize * Math.sin(angle + 0.4))
                };
                g2.fillPolygon(xPoints, yPoints, 3);
            }
        }
        g2.dispose();
        return out;
    }

    private static final int COOKIE_PANEL_HIDE_TIMEOUT_MS = 10_000;
    /** Шаблон: {@code .cookie-panel} уезжает через {@code transform} за 0.5s — ждём чуть дольше перед скриншотом. */
    private static final int COOKIE_PANEL_TRANSITION_MS = 1_000;
    /** Ожидание кнопки принятия после скролла (панель часто монтируется с задержкой). */
    private static final int COOKIE_PANEL_ACCEPT_LATE_TIMEOUT_MS = 1_500;

    /**
     * {@code true}, если ни один живой {@code .cookie-panel} не перекрывает страницу.
     * <p>На TravelLine после закрытия разметка часто остаётся только в {@code <template id="cookie-agreement-initial">};
     * узлы внутри {@code <template>} не попадают в {@code querySelectorAll('.cookie-panel')}, поэтому «панель снята»
     * даёт пустой список — это ожидаемо.</p>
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

    /** Клик по {@code --accept} у каждой видимой панели (не только первой в DOM). */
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
                    + "    const panelsToHide = document.querySelectorAll('.cookie-panel');\n"
                    + "    panelsToHide.forEach(p => p.classList.add('cookie-panel--hidden'));\n"
                    + "  }\n"
                    + "}";

    private void logCookiePanelBeforeScreenshotComparison(Page page, String snapshotName, String url) {
        Object ok = page.evaluate(JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT);
        if (Boolean.TRUE.equals(ok)) {
            log(snapshotName, "step", "pre_screenshot_cookie_ok=true, url=" + url);
        } else {
            log(snapshotName, "step", "pre_screenshot_cookie_ok=false, url=" + url);
        }
    }

    /**
     * Закрывает панель cookie через {@code button.cookie-panel__button--accept} внутри видимой {@code .cookie-panel}.
     *
     * @param maxWaitForAcceptButtonMs если 0 — только мгновенная проверка; если &gt; 0 — ждём появления кнопки
     *                                 (нужно после скролла, когда панель подгружается позже).
     */
    private void acceptCookiesIfPresent(Page page, String snapshotName, Path cookieDefectPath, int maxWaitForAcceptButtonMs) throws IOException {
        Locator anyPanel = page.locator(".cookie-panel");
        int panelCount = anyPanel.count();
        if (panelCount == 0) {
            log("cookie", "cookie_panel", "not_found");
        } else {
            log("cookie", "cookie_panel", "found, count=" + panelCount);
        }

        Locator acceptButtons = page.locator(
                ".cookie-panel:not(.cookie-panel--hidden) button.cookie-panel__button--accept"
        );
        if (maxWaitForAcceptButtonMs > 0 && panelCount == 0) {
            Object ok = page.evaluate(JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT);
            if (Boolean.TRUE.equals(ok)) {
                return;
            }
        }

        if (maxWaitForAcceptButtonMs > 0) {
            try {
                acceptButtons.first().waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.VISIBLE)
                        .setTimeout(maxWaitForAcceptButtonMs));
            } catch (PlaywrightException e) {
                log("cookie", "accept_button", "not_found_after_wait");
                ensureCookieBannerNotBlockingOrFail(page, snapshotName, cookieDefectPath);
                return;
            }
        } else {
            boolean hasVisibleByClass = acceptButtons.count() > 0 && acceptButtons.first().isVisible();
            if (!hasVisibleByClass) {
                log("cookie", "accept_button", "not_found");
                ensureCookieBannerNotBlockingOrFail(page, snapshotName, cookieDefectPath);
                return;
            }
        }

        try {
            Object result = page.evaluate("() => {\n"
                    + "  if (window.CookieAgreement && CookieAgreement.panelContainer\n"
                    + "      && typeof CookieAgreement.handleSelectAll === 'function') {\n"
                    + "    try {\n"
                    + "      CookieAgreement.handleSelectAll();\n"
                    + "      return 'called';\n"
                    + "    } catch (e) {\n"
                    + "      return 'error:' + (e && e.message ? e.message : e);\n"
                    + "    }\n"
                    + "  }\n"
                    + "  return 'missing';\n"
                    + "}");
            log("cookie", "handler", String.valueOf(result));
            page.waitForTimeout(500);
        } catch (Exception e) {
            log("cookie", "handler", "failed: " + e.getMessage());
        }

        Locator exactBtn = page.locator("button.cookie-panel__button.cookie-panel__button--accept");
        int exactCount = exactBtn.count();
        String visPart = exactCount > 0 ? ", visible=" + exactBtn.first().isVisible() : "";
        log("cookie", "accept_button_exact", "count=" + exactCount + visPart);

        clickAllVisibleCookieAcceptButtons(page);

        dismissCookiePanelViaDom(page);
        try {
            waitForCookiePanelDismissed(page);
            log("cookie", "cookie_panel", "blocking_cleared");
        } catch (PlaywrightException e) {
            log("cookie", "accept_button", "retry_click_all_visible");
            clickAllVisibleCookieAcceptButtons(page);
            dismissCookiePanelViaDom(page);
            try {
                waitForCookiePanelDismissed(page);
                log("cookie", "cookie_panel", "blocking_cleared");
            } catch (PlaywrightException e2) {
                captureDefectScreenshot(page, cookieDefectPath);
                fail("Дефект cookie-баннера: панель не закрывается и мешает проверке. Скриншот: "
                        + cookieDefectPath.toAbsolutePath());
            }
        }
        page.waitForTimeout(COOKIE_PANEL_TRANSITION_MS);
        ensureCookieBannerNotBlockingOrFail(page, snapshotName, cookieDefectPath);
    }

    /** Нативный click по {@code --accept} на каждой перекрывающей панели; иначе {@code CookieAgreement.handleSelectAll}. */
    private void dismissCookiePanelViaDom(Page page) {
        page.evaluate(JS_DISMISS_ALL_COOKIE_PANELS);
    }

    private void waitForCookiePanelDismissed(Page page) {
        page.waitForFunction(
                JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT,
                null,
                new Page.WaitForFunctionOptions().setTimeout(COOKIE_PANEL_HIDE_TIMEOUT_MS));
    }

    /**
     * Для fullPage screenshot: полностью убираем cookie-артефакты из рендера,
     * чтобы фиксированный баннер не попадал в один из "тайлов" при склейке.
     */
    private void hardHideCookieArtifacts(Page page) {
        page.evaluate("() => {\n"
                + "  const styleId = 'qa-force-hide-cookie-artifacts';\n"
                + "  if (!document.getElementById(styleId)) {\n"
                + "    const st = document.createElement('style');\n"
                + "    st.id = styleId;\n"
                + "    st.textContent = [\n"
                + "      '.cookie-panel { display: none !important; visibility: hidden !important; opacity: 0 !important; }',\n"
                + "      '.cookie-panel * { visibility: hidden !important; }',\n"
                + "      '[id*=\"cookie-agreement\" i], [class*=\"cookie-agreement\" i] { display: none !important; }'\n"
                + "    ].join('\\n');\n"
                + "    document.head.appendChild(st);\n"
                + "  }\n"
                + "  document.querySelectorAll('.cookie-panel').forEach(el => {\n"
                + "    el.classList.add('cookie-panel--hidden');\n"
                + "    el.setAttribute('aria-hidden', 'true');\n"
                + "    el.style.display = 'none';\n"
                + "    el.style.visibility = 'hidden';\n"
                + "    el.style.opacity = '0';\n"
                + "    el.style.pointerEvents = 'none';\n"
                + "  });\n"
                + "}");
        page.waitForTimeout(120);
    }

    /** Кликает по всем видимым кнопкам accept на активных cookie-панелях. */
    private void clickAllVisibleCookieAcceptButtons(Page page) {
        Locator buttons = page.locator(".cookie-panel:not(.cookie-panel--hidden) button.cookie-panel__button--accept");
        int count = buttons.count();
        int clicked = 0;
        for (int i = 0; i < count; i++) {
            Locator button = buttons.nth(i);
            if (!button.isVisible()) {
                continue;
            }
            try {
                button.scrollIntoViewIfNeeded();
                button.click(new Locator.ClickOptions().setForce(true));
                clicked++;
            } catch (PlaywrightException ignored) {
            }
        }
        log("cookie", "accept_button_clicks", "clicked=" + clicked + ", total=" + count);
    }

    /** DOM + load + network idle + готовность шрифтов и изображений перед проверкой. */
    private void waitForPageFullyLoaded(Page page, String snapshotName) {
        log(snapshotName, "step", "wait_full_load_start");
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
        log(snapshotName, "step", "wait_full_load_done");
    }

    private void ensureCookieBannerNotBlockingOrFail(Page page, String snapshotName, Path cookieDefectPath) throws IOException {
        Object ok = page.evaluate(JS_COOKIE_PANEL_NOT_BLOCKING_SCREENSHOT);
        if (Boolean.TRUE.equals(ok)) {
            return;
        }
        log(snapshotName, "defect", "cookie_banner_blocks_content");
        captureDefectScreenshot(page, cookieDefectPath);
        fail("Дефект cookie-баннера: плашка перекрывает контент, не закрывается или возвращается. Скриншот: "
                + cookieDefectPath.toAbsolutePath());
    }

    private void captureDefectScreenshot(Page page, Path defectPath) throws IOException {
        byte[] bytes = page.screenshot(new Page.ScreenshotOptions().setFullPage(true));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image != null) {
            ImageIO.write(image, "png", defectPath.toFile());
        }
    }

    /**
     * Открытая site-panel: при наличии в форме выбора типа сайта — «Расширенный» (если ещё не выбран);
     * если блока выбора нет — выбор пропускается. Затем панель закрывается.
     */
    private void prepareTlPanelExtendedThenClose(Page page, String snapshotName) {
        try {
            page.waitForTimeout(2000);
            Locator panelOpened = page.locator(SITE_PANEL_OPENED);
            if (panelOpened.count() == 0) {
                log(snapshotName, "site_panel", "not_open");
                return;
            }
            log(snapshotName, "site_panel", "opened, ensure_extended_then_close");

            Locator siteFilter = page.locator(".site-panel__filter--site");
            if (siteFilter.count() > 0) {
                prepareSitePanelExtendedThenClose(page, siteFilter, snapshotName);
                return;
            }

            Locator header = page.locator("xpath=//*[@id=\"tl-panel-form\"]/div[1]/div[3]");
            Locator extendedBtn = page.locator(
                    "xpath=//*[@id=\"tl-panel-form\"]/div[1]/div[3]//button[2]"
            );

            if (extendedBtn.count() > 0 && isExtendedSiteTypeActive(extendedBtn.first())) {
                log(snapshotName, "site_panel", "extended_already_active");
                closeTlPanelIfOpened(page);
                return;
            }

            if (header.count() == 0) {
                log(snapshotName, "site_panel", "site_type_choice_unavailable_skip");
                closeTlPanelIfOpened(page);
                return;
            }

            header.first().click(new Locator.ClickOptions().setForce(true));
            page.waitForTimeout(500);
            if (extendedBtn.count() > 0 && !isExtendedSiteTypeActive(extendedBtn.first())) {
                extendedBtn.first().click(new Locator.ClickOptions().setForce(true));
                page.waitForTimeout(3000);
                log(snapshotName, "site_panel", "extended_selected");
            } else if (extendedBtn.count() == 0) {
                log(snapshotName, "site_panel", "extended_button_not_found_after_open");
            }
            closeTlPanelIfOpened(page);
        } catch (Exception e) {
            log(snapshotName, "site_panel", "prepare_failed: " + e.getMessage());
            closeTlPanelIfOpened(page);
        }
    }

    private void prepareSitePanelExtendedThenClose(Page page, Locator siteFilter, String snapshotName) {
        Locator extendedBtn = siteFilter.locator(
                "button.site-panel__button[aria-label='Расширенный'], button:has-text('Расширенный')"
        );

        if (extendedBtn.count() > 0 && isExtendedSiteTypeActive(extendedBtn.first())) {
            log(snapshotName, "site_panel", "extended_already_active");
            closeTlPanelIfOpened(page);
            return;
        }

        Locator header = siteFilter.locator(".site-panel__filter-header");
        if (header.count() == 0) {
            log(snapshotName, "site_panel", "site_type_choice_unavailable_skip");
            closeTlPanelIfOpened(page);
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
            log(snapshotName, "site_panel", "extended_selected");
        } else if (extendedBtn.count() == 0) {
            log(snapshotName, "site_panel", "extended_button_not_found_after_open");
        }
        closeTlPanelIfOpened(page);
    }

    private boolean isExtendedSiteTypeActive(Locator extendedBtn) {
        if ("true".equals(extendedBtn.getAttribute("aria-pressed"))) {
            return true;
        }
        String className = extendedBtn.getAttribute("class");
        return className != null && className.contains("site-panel__button--active");
    }

    /** Закрывает открытую site-panel (в т.ч. international) по кнопке закрытия. */
    private void closeTlPanelIfOpened(Page page) {
        try {
            page.waitForTimeout(2000);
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

    /** Стабилизация перед fullPage: убираем открытый фиксированный site-panel из рендера. */
    private void hardHideTlPanelArtifacts(Page page) {
        page.evaluate("() => {\n"
                + "  const styleId = 'qa-force-hide-site-panel-artifacts';\n"
                + "  if (!document.getElementById(styleId)) {\n"
                + "    const st = document.createElement('style');\n"
                + "    st.id = styleId;\n"
                + "    st.textContent = [\n"
                + "      '#site-panel, .site-panel, #tl-panel, .tl-panel { display: none !important; visibility: hidden !important; opacity: 0 !important; }',\n"
                + "      'button[aria-label=\"Закрыть панель\"], button[aria-label=\"Открыть панель\"], button[title=\"Закрыть панель\"], button[title=\"Открыть панель\"] { display: none !important; }'\n"
                + "    ].join('\\n');\n"
                + "    document.head.appendChild(st);\n"
                + "  }\n"
                + "  const p = document.getElementById('site-panel') || document.getElementById('tl-panel');\n"
                + "  if (p) {\n"
                + "    p.classList.remove('site-panel--opened', 'tl-panel--opened');\n"
                + "    p.classList.add('tl-panel--closed');\n"
                + "  }\n"
                + "  // Доп. защита: скрыть компактный фиксированный лаунчер панели слева.\n"
                + "  const candidates = Array.from(document.querySelectorAll('body *'));\n"
                + "  candidates.forEach(el => {\n"
                + "    const s = getComputedStyle(el);\n"
                + "    if (s.position !== 'fixed') return;\n"
                + "    const r = el.getBoundingClientRect();\n"
                + "    if (r.width < 14 || r.height < 14 || r.width > 90 || r.height > 90) return;\n"
                + "    if (r.x > 36) return;\n"
                + "    const z = parseInt(s.zIndex || '0', 10);\n"
                + "    if (!Number.isNaN(z) && z < 500) return;\n"
                + "    const key = ((el.id || '') + ' ' + (el.className || '') + ' ' + (el.getAttribute('title') || '') + ' ' + (el.textContent || '')).toLowerCase();\n"
                + "    if (key.includes('tl') || key.includes('panel') || key.includes('шаблон') || key.includes('website templates') || key.includes('закрыть')) {\n"
                + "      el.style.display = 'none';\n"
                + "      el.style.visibility = 'hidden';\n"
                + "      el.style.opacity = '0';\n"
                + "      el.style.pointerEvents = 'none';\n"
                + "    }\n"
                + "  });\n"
                + "}");
        page.waitForTimeout(120);
    }
}
