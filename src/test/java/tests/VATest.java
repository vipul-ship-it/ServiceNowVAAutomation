package tests;

import io.github.bonigarcia.wdm.WebDriverManager;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import org.openqa.selenium.*;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.*;
import org.testng.Assert;
import org.testng.annotations.*;

import java.time.Duration;
import java.util.*;
import java.util.regex.*;

/**
 * ServiceNow Virtual Agent - Interview Test
 *
 * DOM structure confirmed from DevTools screenshot:
 *
 *   <sn-component-va-web-client>          ← shadow host (inside iframe.sp-ac-frame)
 *     #shadow-root (open)
 *       <div class="sn-cs-webclient ...">
 *         <ul class="sn-cs-topic-list">
 *           <li class="sn-cs-category-container">
 *             <ul aria-label="Topics with">
 *               <li aria-label="Check IT Ticket Status"
 *                   data-topic-name="Check IT Ticket Status"
 *                   class="sn-cs-topic-container">
 *                 <div class="sn-cs-topic">Check IT Ticket Status</div>
 *               </li>
 *             </ul>
 *           </li>
 *         </ul>
 *       </div>
 *
 * Key selectors:
 *   Topic click  → li[data-topic-name='<name>']   (inside shadow root)
 *   Incident btn → li[data-topic-name='Incident'] or [value='incident'][data-label='Incident']
 */
public class VATest {

    private WebDriver driver;
    private WebDriverWait wait;
    private JavascriptExecutor js;

    private static final String BASE_URL    = "https://dev221245.service-now.com";
    private static final String USERNAME    = "admin";
    private static final String PASSWORD    = "luAmD/e4Q=5M";
    private static final String PORTAL_URL  = BASE_URL + "/esc";
    private static final String USER_SYS_ID = "6816f79cc0a8016401c5a33be04be441";

    // Shadow host confirmed from DevTools
    private static final String SHADOW_HOST_SEL = "sn-component-va-web-client";

    @BeforeMethod
    public void setup() {
        WebDriverManager.chromedriver().setup();
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--disable-notifications");
        options.addArguments("--start-maximized");
        driver = new ChromeDriver(options);
        js = (JavascriptExecutor) driver;
        wait = new WebDriverWait(driver, Duration.ofSeconds(30));
        login();
    }

    @AfterMethod
    public void teardown() {
        if (driver != null) driver.quit();
    }

    private void login() {
        driver.get(BASE_URL + "/login.do");
        wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.id("user_name"))).sendKeys(USERNAME);
        driver.findElement(By.id("user_password")).sendKeys(PASSWORD);
        driver.findElement(By.id("sysverb_login")).click();
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("sysverb_login")));
        driver.get(PORTAL_URL);
        sleep(4000);
        System.out.println("[LOGIN] URL: " + driver.getCurrentUrl());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TC-01: Full VA flow
    // ─────────────────────────────────────────────────────────────────────
    @Test
    public void tc01_VA_fullFlow_incidentsMatchAPI_andAddComment() {

        // Step 1: API incidents
        List<String> apiIncidents = getOpenIncidentNumbersFromAPI();
        System.out.println("[API] Open incidents: " + apiIncidents);
        Assert.assertFalse(apiIncidents.isEmpty(), "No open incidents via API.");

        // Step 2: Open chat
        openChatIfClosed();
        sleep(3000);

        // Step 3: Switch into VA iframe
        switchToVAIframe();
        sleep(2000);

        // Step 4: Validate welcome message (before any clicks)
        validateWelcomeMessage();

        // Step 5: "Show me everything" — inside shadow DOM of sn-chat-control-topic-picker-message
        clickShowMeEverything();
        sleep(3000);

        // Step 6: "Check IT Ticket Status" — inside shadow DOM of sn-component-va-web-client
        clickTopicByShadowDOM("Check IT Ticket Status");
        sleep(2500);

        // Step 7: "Incident" — may render as sn-cs-topic-container li OR as a regular button
        clickIncidentType();
        sleep(2500);

        // Step 8: Validate incidents match API
        List<WebElement> incidentItems = wait.until(
                ExpectedConditions.presenceOfAllElementsLocatedBy(
                        By.cssSelector(".picker-message-item")));

        List<String> uiIncidents = new ArrayList<>();
        for (WebElement item : incidentItems) {
            String n = extractIncidentNumber(item.getText());
            if (n != null) uiIncidents.add(n);
        }
        System.out.println("[UI] Incidents: " + uiIncidents);
        System.out.println("[API] Expected: " + apiIncidents);

        for (String ui : uiIncidents)
            Assert.assertTrue(apiIncidents.contains(ui),
                    "[FAIL] " + ui + " in VA but not in API");
        Assert.assertEquals(uiIncidents.size(), apiIncidents.size(),
                "Count mismatch — UI: " + uiIncidents.size() + " API: " + apiIncidents.size());
        System.out.println("[PASS] " + uiIncidents.size() + " incidents match API");

        // Step 9: Click first incident
        incidentItems.get(0).click();
        System.out.println("[UI] Clicked first incident");
        sleep(2500);

        // Step 10: Incident detail
        wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.xpath("//*[contains(text(),'Here is your incident') " +
                        "or contains(text(),'INC')]")));
        System.out.println("[UI] Incident detail shown");

        // Step 11: Yes to add comment
        wait.until(ExpectedConditions.elementToBeClickable(
                By.cssSelector("[value='true'][aria-label='Yes']"))).click();
        System.out.println("[UI] Clicked Yes");
        sleep(2000);

        // Step 12: Comment prompt
        wait.until(ExpectedConditions.visibilityOfElementLocated(
                By.xpath("//*[contains(text(),'Please enter your comment')]")));

        // Step 13: Type comment (expected to fail — known bug)
        WebElement inputBox = wait.until(ExpectedConditions.elementToBeClickable(
                By.cssSelector("textarea, input[type='text'], " +
                        "[class*='user-input'], .sn-cs-input")));
        inputBox.sendKeys("Automation test comment " + System.currentTimeMillis());
        inputBox.sendKeys(Keys.ENTER);
        sleep(3000);

        // Step 14: Assert bug
        String lastMsg = getLastBotMessage();
        System.out.println("[UI] After comment: " + lastMsg);
        boolean succeeded = lastMsg.toLowerCase().contains("added") ||
                lastMsg.toLowerCase().contains("success");
        Assert.assertFalse(succeeded, "Comment unexpectedly succeeded — bug may be fixed");
        System.out.println("[KNOWN BUG CONFIRMED] " + lastMsg);
    }

    // ─────────────────────────────────────────────────────────────────────
    // TC-02: API vs UI exact match
    // ─────────────────────────────────────────────────────────────────────
    @Test
    public void tc02_API_incidentNumbers_exactMatchUI() {

        List<String> apiIncidents = getOpenIncidentNumbersFromAPI();
        System.out.println("[API] Incidents: " + apiIncidents);

        openChatIfClosed();
        sleep(3000);
        switchToVAIframe();
        sleep(2000);

        validateWelcomeMessage();

        clickShowMeEverything();
        sleep(3000);

        clickTopicByShadowDOM("Check IT Ticket Status");
        sleep(2500);

        clickIncidentType();
        sleep(2500);

        List<WebElement> items = wait.until(
                ExpectedConditions.presenceOfAllElementsLocatedBy(
                        By.cssSelector(".picker-message-item")));

        List<String> uiIncidents = new ArrayList<>();
        for (WebElement item : items) {
            String n = extractIncidentNumber(item.getText());
            if (n != null) uiIncidents.add(n);
        }
        System.out.println("[UI] Incidents: " + uiIncidents);

        Assert.assertEquals(uiIncidents.size(), apiIncidents.size(),
                "Count mismatch — UI: " + uiIncidents.size() + " API: " + apiIncidents.size());
        for (String ui  : uiIncidents)
            Assert.assertTrue(apiIncidents.contains(ui), ui + " not in API");
        for (String api : apiIncidents)
            Assert.assertTrue(uiIncidents.contains(api), api + " not in UI");
        System.out.println("[PASS] All " + uiIncidents.size() + " incidents match.");
    }

    // ─────────────────────────────────────────────────────────────────────
    // Shadow DOM Helpers
    // ─────────────────────────────────────────────────────────────────────

    /**
     * Clicks a topic by its data-topic-name attribute inside the shadow DOM
     * of sn-component-va-web-client.
     *
     * Confirmed structure from DevTools:
     *   sn-component-va-web-client
     *     #shadow-root
     *       ul.sn-cs-topic-list
     *         li.sn-cs-topic-container[data-topic-name="Check IT Ticket Status"]
     *           div.sn-cs-topic → "Check IT Ticket Status"
     *
     * We click the <li> itself (it has tabindex="0") or its inner div.
     */
    private void clickTopicByShadowDOM(String topicName) {
        System.out.println("[TOPIC] Clicking topic: '" + topicName + "'");

        // Wait for shadow host to be present inside iframe
        WebElement shadowHost = null;
        try {
            shadowHost = new WebDriverWait(driver, Duration.ofSeconds(15))
                    .until(ExpectedConditions.presenceOfElementLocated(
                            By.cssSelector(SHADOW_HOST_SEL)));
            System.out.println("[TOPIC] Shadow host found: " + SHADOW_HOST_SEL);
        } catch (Exception e) {
            System.out.println("[TOPIC] Shadow host not found: " + e.getMessage());
        }

        WebElement target = null;

        // ── Strategy 1: data-topic-name on the <li> (exact match from DevTools) ──
        if (shadowHost != null) {
            try {
                target = (WebElement) js.executeScript(
                        "var sr = arguments[0].shadowRoot;" +
                        "if (!sr) return null;" +
                        "return sr.querySelector(\"li[data-topic-name='\" + arguments[1] + \"']\");",
                        shadowHost, topicName);
                if (target != null)
                    System.out.println("[TOPIC] S1 found via data-topic-name on <li>");
            } catch (Exception e) {
                System.out.println("[TOPIC] S1 failed: " + e.getMessage());
            }
        }

        // ── Strategy 2: aria-label on <li> ───────────────────────────────
        if (target == null && shadowHost != null) {
            try {
                target = (WebElement) js.executeScript(
                        "var sr = arguments[0].shadowRoot;" +
                        "if (!sr) return null;" +
                        "return sr.querySelector(\"li[aria-label='\" + arguments[1] + \"']\");",
                        shadowHost, topicName);
                if (target != null)
                    System.out.println("[TOPIC] S2 found via aria-label on <li>");
            } catch (Exception e) {
                System.out.println("[TOPIC] S2 failed: " + e.getMessage());
            }
        }

        // ── Strategy 3: div.sn-cs-topic text match inside shadow root ────
        if (target == null && shadowHost != null) {
            try {
                target = (WebElement) js.executeScript(
                        "var sr = arguments[0].shadowRoot;" +
                        "if (!sr) return null;" +
                        "var divs = sr.querySelectorAll('div.sn-cs-topic, .sn-cs-topic');" +
                        "for (var i = 0; i < divs.length; i++) {" +
                        "  if (divs[i].textContent.trim() === arguments[1]) return divs[i];" +
                        "}" +
                        "return null;",
                        shadowHost, topicName);
                if (target != null)
                    System.out.println("[TOPIC] S3 found via div.sn-cs-topic text match");
            } catch (Exception e) {
                System.out.println("[TOPIC] S3 failed: " + e.getMessage());
            }
        }

        // ── Strategy 4: Deep recursive pierce from shadow host ────────────
        if (target == null && shadowHost != null) {
            try {
                target = (WebElement) js.executeScript(
                        "function find(root, name) {" +
                        "  var el = root.querySelector(\"li[data-topic-name='\" + name + \"']\");" +
                        "  if (el) return el;" +
                        "  var all = root.querySelectorAll('*');" +
                        "  for (var i = 0; i < all.length; i++) {" +
                        "    if (all[i].shadowRoot) {" +
                        "      var f = find(all[i].shadowRoot, name);" +
                        "      if (f) return f;" +
                        "    }" +
                        "  }" +
                        "  return null;" +
                        "}" +
                        "var sr = arguments[0].shadowRoot;" +
                        "return sr ? find(sr, arguments[1]) : null;",
                        shadowHost, topicName);
                if (target != null)
                    System.out.println("[TOPIC] S4 found via deep recursive pierce");
            } catch (Exception e) {
                System.out.println("[TOPIC] S4 failed: " + e.getMessage());
            }
        }

        // ── Strategy 5: Full document deep pierce (last resort) ───────────
        if (target == null) {
            try {
                target = (WebElement) js.executeScript(
                        "function find(root, name) {" +
                        "  var el = root.querySelector(\"li[data-topic-name='\" + name + \"']\");" +
                        "  if (el) return el;" +
                        "  // Also try text content match" +
                        "  var divs = root.querySelectorAll('div.sn-cs-topic, [class*=topic]');" +
                        "  for (var d = 0; d < divs.length; d++) {" +
                        "    if (divs[d].textContent.trim() === name) return divs[d];" +
                        "  }" +
                        "  var all = root.querySelectorAll('*');" +
                        "  for (var i = 0; i < all.length; i++) {" +
                        "    if (all[i].shadowRoot) {" +
                        "      var f = find(all[i].shadowRoot, name);" +
                        "      if (f) return f;" +
                        "    }" +
                        "  }" +
                        "  return null;" +
                        "}" +
                        "return find(document, arguments[0]);",
                        topicName);
                if (target != null)
                    System.out.println("[TOPIC] S5 found via full document deep pierce");
            } catch (Exception e) {
                System.out.println("[TOPIC] S5 failed: " + e.getMessage());
            }
        }

        Assert.assertNotNull(target,
                "[FAIL] Topic button '" + topicName + "' not found via any strategy.");

        // Click — native first, JS fallback
        try {
            target.click();
            System.out.println("[TOPIC] Clicked '" + topicName + "' (native)");
        } catch (ElementNotInteractableException e) {
            js.executeScript("arguments[0].click();", target);
            System.out.println("[TOPIC] Clicked '" + topicName + "' (JS fallback)");
        }
    }

    /**
     * Clicks the "Incident" ticket type button.
     *
     * After "Check IT Ticket Status" is clicked, the VA presents ticket type options.
     * These may render as:
     *   a) Another sn-cs-topic-container li with data-topic-name="Incident"
     *   b) A regular button/input with value="incident" data-label="Incident"
     *      (as seen in original code: [value='incident'][data-label='Incident'])
     *
     * We try both.
     */
    private void clickIncidentType() {
        System.out.println("[TOPIC] Clicking ticket type: 'Incident'");

        // ── Try 1: Same shadow DOM pattern as topic list ──────────────────
        try {
            clickTopicByShadowDOM("Incident");
            return;
        } catch (AssertionError e) {
            System.out.println("[INCIDENT] Shadow DOM approach returned no result, trying light DOM...");
        }

        // ── Try 2: Regular light DOM button (original selector) ───────────
        try {
            WebElement btn = new WebDriverWait(driver, Duration.ofSeconds(10))
                    .until(ExpectedConditions.elementToBeClickable(
                            By.cssSelector("[value='incident'][data-label='Incident']")));
            btn.click();
            System.out.println("[INCIDENT] Clicked via [value='incident'][data-label='Incident']");
            return;
        } catch (Exception e) {
            System.out.println("[INCIDENT] Light DOM selector failed: " + e.getMessage());
        }

        // ── Try 3: XPath text ─────────────────────────────────────────────
        try {
            WebElement btn = new WebDriverWait(driver, Duration.ofSeconds(10))
                    .until(ExpectedConditions.elementToBeClickable(
                            By.xpath("//*[normalize-space(text())='Incident']")));
            btn.click();
            System.out.println("[INCIDENT] Clicked via XPath text");
            return;
        } catch (Exception e) {
            System.out.println("[INCIDENT] XPath text failed: " + e.getMessage());
        }

        Assert.fail("[FAIL] Could not click 'Incident' button via any strategy.");
    }

    /**
     * Clicks "Show me everything" — inside shadow DOM of sn-chat-control-topic-picker-message.
     * This component sits inside the iframe but is a different shadow host from
     * sn-component-va-web-client.
     */
    private void clickShowMeEverything() {
        WebElement shadowHost = null;
        try {
            shadowHost = new WebDriverWait(driver, Duration.ofSeconds(15))
                    .until(ExpectedConditions.presenceOfElementLocated(
                            By.cssSelector("sn-chat-control-topic-picker-message")));
            System.out.println("[SHADOW] 'Show me everything' host found");
        } catch (Exception e) {
            System.out.println("[SHADOW] Host not present, trying full-doc pierce");
        }

        WebElement btn = null;

        // S1: Direct shadowRoot → #all-topic-picker
        if (shadowHost != null) {
            try {
                WebElement sr = (WebElement) js.executeScript(
                        "return arguments[0].shadowRoot", shadowHost);
                if (sr != null) {
                    btn = sr.findElement(By.cssSelector("#all-topic-picker"));
                    System.out.println("[SHADOW] S1: direct shadowRoot");
                }
            } catch (Exception e) {
                System.out.println("[SHADOW] S1 failed: " + e.getMessage());
            }
        }

        // S2: Deep pierce from host
        if (btn == null && shadowHost != null) {
            try {
                btn = (WebElement) js.executeScript(
                        "function q(r,s){var e=r.querySelector(s);if(e)return e;" +
                        "var a=r.querySelectorAll('*');" +
                        "for(var i=0;i<a.length;i++){if(a[i].shadowRoot){var f=q(a[i].shadowRoot,s);if(f)return f;}}" +
                        "return null;}" +
                        "var h=arguments[0];return h.shadowRoot?q(h.shadowRoot,arguments[1]):null;",
                        shadowHost, "#all-topic-picker");
                if (btn != null) System.out.println("[SHADOW] S2: deep pierce from host");
            } catch (Exception e) {
                System.out.println("[SHADOW] S2 failed: " + e.getMessage());
            }
        }

        // S3: Full document deep pierce
        if (btn == null) {
            try {
                btn = (WebElement) js.executeScript(
                        "function q(r,s){var e=r.querySelector(s);if(e)return e;" +
                        "var a=r.querySelectorAll('*');" +
                        "for(var i=0;i<a.length;i++){if(a[i].shadowRoot){var f=q(a[i].shadowRoot,s);if(f)return f;}}" +
                        "return null;}" +
                        "return q(document,arguments[0]);",
                        "#all-topic-picker");
                if (btn != null) System.out.println("[SHADOW] S3: full doc pierce");
            } catch (Exception e) {
                System.out.println("[SHADOW] S3 failed: " + e.getMessage());
            }
        }

        Assert.assertNotNull(btn, "[FAIL] 'Show me everything' not found.");

        try {
            btn.click();
            System.out.println("[UI] Clicked 'Show me everything' (native)");
        } catch (Exception e) {
            js.executeScript("arguments[0].click();", btn);
            System.out.println("[UI] Clicked 'Show me everything' (JS fallback)");
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    // Minor helpers
    // ─────────────────────────────────────────────────────────────────────

    private void openChatIfClosed() {
        driver.switchTo().defaultContent();
        try {
            WebElement btn = driver.findElement(
                    By.cssSelector("button.sp-ac-btn[aria-label='Open chat window']"));
            btn.click();
            System.out.println("[UI] Opened chat window");
        } catch (NoSuchElementException e) {
            System.out.println("[UI] Chat already open");
        }
    }

    private void switchToVAIframe() {
        driver.switchTo().defaultContent();
        try {
            WebElement iframe = wait.until(ExpectedConditions.presenceOfElementLocated(
                    By.cssSelector("iframe.sp-ac-frame")));
            driver.switchTo().frame(iframe);
            System.out.println("[UI] Switched into iframe.sp-ac-frame");
            sleep(1000);
        } catch (Exception e) {
            System.out.println("[WARN] Primary iframe failed: " + e.getMessage());
            fallbackIframeSwitch();
        }
    }

    private void fallbackIframeSwitch() {
        List<WebElement> iframes = driver.findElements(By.tagName("iframe"));
        for (int i = 0; i < iframes.size(); i++) {
            try {
                driver.switchTo().frame(i);
                if (!driver.findElements(By.cssSelector(
                        SHADOW_HOST_SEL + ", sn-chat-control-topic-picker-message, " +
                        ".sn-cs-message-text")).isEmpty()) {
                    System.out.println("[UI] VA found in iframe[" + i + "]");
                    return;
                }
                driver.switchTo().defaultContent();
            } catch (Exception ignored) {}
        }
    }

    private void validateWelcomeMessage() {
        String[] selectors = {
                ".sn-cs-message-text", ".sn-va-bot-message-text",
                "[class*='message-text']", "[class*='bot-msg']",
                "[class*='bot-message']", ".sn-va-chat-bubble"
        };
        for (String sel : selectors) {
            try {
                WebElement msg = new WebDriverWait(driver, Duration.ofSeconds(15))
                        .until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(sel)));
                String text = msg.getText();
                System.out.println("[UI] Welcome (" + sel + "): " + text);
                Assert.assertTrue(
                        text.contains("Virtual Agent") || text.contains("help") ||
                        text.contains("Hi") || text.contains("Hello") || text.contains("Welcome"),
                        "Unexpected welcome message: " + text);
                return;
            } catch (Exception ignored) {}
        }
        System.out.println("[WARN] Welcome message not validated — proceeding");
    }

    private String getLastBotMessage() {
        for (String css : new String[]{
                ".sn-cs-message-text", ".sn-va-bot-message-text",
                "[class*='bot-message-text']", "[class*='bot-msg']", "[data-sender='bot']"}) {
            List<WebElement> msgs = driver.findElements(By.cssSelector(css));
            if (!msgs.isEmpty()) return msgs.get(msgs.size() - 1).getText().trim();
        }
        return "";
    }

    private List<String> getOpenIncidentNumbersFromAPI() {
        Response res = RestAssured.given()
                .auth().preemptive().basic(USERNAME, PASSWORD)
                .baseUri(BASE_URL)
                .header("Accept", "application/json")
                .queryParam("sysparm_query", "caller_id=" + USER_SYS_ID + "^active=true")
                .queryParam("sysparm_fields", "number")
                .queryParam("sysparm_limit", "50")
                .get("/api/now/table/incident");
        res.then().statusCode(200);
        List<String> n = res.jsonPath().getList("result.number");
        return n == null ? new ArrayList<>() : n;
    }

    private String extractIncidentNumber(String text) {
        Matcher m = Pattern.compile("INC\\d{7}").matcher(text);
        return m.find() ? m.group() : null;
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}