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

public class VATest {

    private WebDriver driver;
    private WebDriverWait wait;
    private JavascriptExecutor js;

    private static final String BASE_URL    = "https://dev221245.service-now.com";
    private static final String USERNAME    = "admin";
    private static final String PASSWORD    = "luAmD/e4Q=5M";
    private static final String PORTAL_URL  = BASE_URL + "/esc";
    private static final String USER_SYS_ID = "6816f79cc0a8016401c5a33be04be441";

    @BeforeMethod
    public void setup() {
        WebDriverManager.chromedriver().setup();
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--disable-notifications", "--start-maximized");
        driver = new ChromeDriver(options);
        js   = (JavascriptExecutor) driver;
        wait = new WebDriverWait(driver, Duration.ofSeconds(30));
        login();
    }

    @AfterMethod
    public void teardown() {
        if (driver != null) {
        	endConversation();
        	driver.quit();    
        }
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

    @Test
    public void tc01_VA_fullFlow_incidentsMatchAPI_andAddComment() {

        List<String> apiIncidents = getOpenIncidentNumbersFromAPI();
        System.out.println("[API] Open incidents: " + apiIncidents);
        Assert.assertFalse(apiIncidents.isEmpty(), "No open incidents via API.");

        openChatIfClosed();
        sleep(3000);
        switchToVAIframe();
        sleep(2000);
        clickShowMeEverything();
        sleep(3000);
        clickTopicByShadowDOM("Check IT Ticket Status");
        sleep(2500);
        clickPickerMessageItem("incident");
        sleep(2500);

        List<String> uiIncidents = getIncidentNumbersFromPickerItems();
        System.out.println("[UI]  Incidents: " + uiIncidents);
        System.out.println("[API] Expected:  " + apiIncidents);

        Assert.assertEquals(uiIncidents.size(), apiIncidents.size(),
                "Count mismatch — UI: " + uiIncidents.size() + " | API: " + apiIncidents.size());
        for (String ui : uiIncidents)
            Assert.assertTrue(apiIncidents.contains(ui),
                    "[FAIL] " + ui + " in VA but NOT in API");
        System.out.println("[PASS] " + uiIncidents.size() + " incidents match API exactly");

        clickFirstPickerItem();
        sleep(2500);

        boolean incidentDetailShown = new WebDriverWait(driver, Duration.ofSeconds(20)).until(d -> {
            Object result = js.executeScript(
                "function deepText(root) {" +
                "  var all = root.querySelectorAll('*');" +
                "  for (var i = 0; i < all.length; i++) {" +
                "    if (all[i].shadowRoot) {" +
                "      var found = deepText(all[i].shadowRoot);" +
                "      if (found) return found;" +
                "    }" +
                "    var txt = all[i].textContent || '';" +
                "    if (txt.includes('Here is your incident') || /INC\\d{7}/.test(txt)) return txt;" +
                "  }" +
                "  return null;" +
                "}" +
                "return deepText(document);");
            return result != null;
        });
        Assert.assertTrue(incidentDetailShown, "[FAIL] Incident detail message not found in shadow DOM");
        System.out.println("[UI] Incident detail shown (shadow DOM verified)");

        new WebDriverWait(driver, Duration.ofSeconds(15)).until(d -> {
            Object el = js.executeScript(
                "function deepFind(root, val) {" +
                "  if (root.querySelector('div.picker-message-item[value=\"' + val + '\"]')) return true;" +
                "  var all = root.querySelectorAll('*');" +
                "  for (var i=0;i<all.length;i++) { if(all[i].shadowRoot && deepFind(all[i].shadowRoot, val)) return true; }" +
                "  return false;" +
                "} return deepFind(document, arguments[0]);", "true");
            return Boolean.TRUE.equals(el);
        });
        System.out.println("[UI] Yes/No picker detected");
        clickPickerMessageItem("true");
        sleep(2000);

        boolean commentPromptShown = new WebDriverWait(driver, Duration.ofSeconds(20)).until(d ->
        Boolean.TRUE.equals(js.executeScript(
            "function deepFind(root) {" +
            "  var all = root.querySelectorAll('*');" +
            "  for (var i = 0; i < all.length; i++) {" +
            "    if (all[i].shadowRoot && deepFind(all[i].shadowRoot)) return true;" +
            "    if ((all[i].textContent || '').includes('Please enter your comment')) return true;" +
            "  }" +
            "  return false;" +
            "}" +
            "return deepFind(document);"))
    );
    Assert.assertTrue(commentPromptShown, "[FAIL] 'Please enter your comment' prompt not found in shadow DOM");
    System.out.println("[UI] Comment prompt shown (shadow DOM verified)");

    WebElement inputBox = new WebDriverWait(driver, Duration.ofSeconds(20)).until(d -> {
        WebElement el = (WebElement) js.executeScript(
            "var host = document.querySelector('sn-component-va-web-client');" +
            "if (!host || !host.shadowRoot) return null;" +
            "return host.shadowRoot.querySelector('textarea.sn-chat-input-element');");
        return (el != null) ? el : null;
    });
    
    Assert.assertNotNull(inputBox, "[FAIL] Comment input textarea not found in shadow DOM");
    String comment = "Automation test comment " + System.currentTimeMillis();
    js.executeScript(
        "var el = arguments[0];" +
        "el.focus();" +
        "el.value = arguments[1];" +
        "el.dispatchEvent(new Event('input',  {bubbles:true}));" +
        "el.dispatchEvent(new Event('change', {bubbles:true}));",
        inputBox, comment);
    sleep(400);
    
    js.executeScript(
    	    "var el = arguments[0];" +
    	    "el.dispatchEvent(new KeyboardEvent('keydown', {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true}));" +
    	    "el.dispatchEvent(new KeyboardEvent('keyup',   {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true}));",
    	    inputBox);
    	sleep(500);

    System.out.println("[UI] Comment submitted via shadow DOM textarea");

        String lastMsg = getLastBotMessage();
        System.out.println("[UI] After comment: " + lastMsg);
        boolean succeeded = lastMsg.toLowerCase().contains("added")
                || lastMsg.toLowerCase().contains("success");
        Assert.assertFalse(succeeded, "Comment unexpectedly succeeded — known bug may be fixed!");
        System.out.println("[KNOWN BUG CONFIRMED] Add comment failed as expected: " + lastMsg);
    }
    
   private void clickPickerMessageItem(String value) {
    System.out.println("[PICKER] Clicking item value='" + value + "'");

    // S1: Deep pierce through ALL shadow roots
    try {
        WebElement el = (WebElement) js.executeScript(
            "function deepFind(root, val) {" +
            "  var items = root.querySelectorAll('div.picker-message-item[value=\"' + val + '\"]');" +
            "  if (items.length > 0) return items[items.length - 1];" + // last = most recent
            "  var all = root.querySelectorAll('*');" +
            "  for (var i = 0; i < all.length; i++) {" +
            "    if (all[i].shadowRoot) {" +
            "      var found = deepFind(all[i].shadowRoot, val);" +
            "      if (found) return found;" +
            "    }" +
            "  }" +
            "  return null;" +
            "}" +
            "return deepFind(document, arguments[0]);", value);

        if (el != null) {
            // Scroll into view + click
            js.executeScript("arguments[0].scrollIntoView({block:'center'});", el);
            sleep(300);
            js.executeScript("arguments[0].dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));", el);
            System.out.println("[PICKER] S1 deep-pierce clicked value='" + value + "'");
            return;
        }
    } catch (Exception e) {
        System.out.println("[PICKER] S1 failed: " + e.getMessage());
    }
    
    try {
        List<WebElement> hosts = driver.findElements(By.cssSelector("sn-chat-control-text-picker"));
        for (int i = hosts.size() - 1; i >= 0; i--) {
            WebElement el = (WebElement) js.executeScript(
                "var sr = arguments[0].shadowRoot;" +
                "if (!sr) return null;" +
                "return sr.querySelector(\"div.picker-message-item[value='\" + arguments[1] + \"']\");",
                hosts.get(i), value);
            if (el != null) {
                js.executeScript("arguments[0].dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));", el);
                System.out.println("[PICKER] S2 clicked via sn-chat-control-text-picker[" + i + "] shadow root");
                return;
            }
        }
    } catch (Exception e) {
        System.out.println("[PICKER] S2 failed: " + e.getMessage());
    }

    try {
        Map<String, String> labelMap = new HashMap<>();
        labelMap.put("true",        "Yes");
        labelMap.put("false",       "No");
        labelMap.put("incident",    "Incident");
        labelMap.put("sc_req_item", "Requested Item");
        String ariaLabel = labelMap.getOrDefault(value, value);

        WebElement el = (WebElement) js.executeScript(
            "function findByAria(root, label) {" +
            "  var el = root.querySelector(\"div.picker-message-item[aria-label='\" + label + \"']\");" +
            "  if (el) return el;" +
            "  var all = root.querySelectorAll('*');" +
            "  for (var i = 0; i < all.length; i++) {" +
            "    if (all[i].shadowRoot) {" +
            "      var f = findByAria(all[i].shadowRoot, label);" +
            "      if (f) return f;" +
            "    }" +
            "  }" +
            "  return null;" +
            "}" +
            "return findByAria(document, arguments[0]);", ariaLabel);

        if (el != null) {
            js.executeScript("arguments[0].dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));", el);
            System.out.println("[PICKER] S3 clicked via aria-label='" + ariaLabel + "'");
            return;
        }
    } catch (Exception e) {
        System.out.println("[PICKER] S3 failed: " + e.getMessage());
    }

    Assert.fail("[FAIL] Could not click picker item value='" + value + "'");
}
    private List<String> getIncidentNumbersFromPickerItems() {
        sleep(2000);
        List<String> incidents = new ArrayList<>();
        try {
            List<WebElement> items = new WebDriverWait(driver, Duration.ofSeconds(15))
                    .until(ExpectedConditions.presenceOfAllElementsLocatedBy(
                            By.cssSelector("div.picker-message-item")));
            for (WebElement item : items) {
                String inc = extractIncidentNumber(item.getText());
                if (inc != null) incidents.add(inc);
            }
            if (!incidents.isEmpty()) return incidents;
        } catch (Exception ignored) {}

 
        try {
            String allText = (String) js.executeScript(
                    "function getAll(root) {" +
                    "  var t = '';" +
                    "  var items = root.querySelectorAll('div.picker-message-item');" +
                    "  for (var i = 0; i < items.length; i++) t += items[i].textContent + '|';" +
                    "  var all = root.querySelectorAll('*');" +
                    "  for (var j = 0; j < all.length; j++) {" +
                    "    if (all[j].shadowRoot) t += getAll(all[j].shadowRoot);" +
                    "  }" +
                    "  return t;" +
                    "}" +
                    "return getAll(document);");
            Matcher m = Pattern.compile("INC\\d{7}").matcher(allText);
            Set<String> seen = new LinkedHashSet<>();
            while (m.find()) seen.add(m.group());
            incidents.addAll(seen);
        } catch (Exception ignored) {}

        return incidents;
    }

    private void clickFirstPickerItem() {
        try {
            List<WebElement> items = driver.findElements(By.cssSelector("div.picker-message-item"));
            for (WebElement item : items) {
                if (extractIncidentNumber(item.getText()) != null) {
                    js.executeScript("arguments[0].click();", item);
                    System.out.println("[PICKER] Clicked first incident: " + item.getText());
                    return;
                }
            }
        } catch (Exception ignored) {}
        // Shadow pierce fallback
        js.executeScript(
                "function find(root) {" +
                "  var items = root.querySelectorAll('div.picker-message-item');" +
                "  for (var i = 0; i < items.length; i++) {" +
                "    if (/INC\\d{7}/.test(items[i].textContent)) { items[i].click(); return; }" +
                "  }" +
                "  var all = root.querySelectorAll('*');" +
                "  for (var j = 0; j < all.length; j++) {" +
                "    if (all[j].shadowRoot) find(all[j].shadowRoot);" +
                "  }" +
                "} find(document);");
        System.out.println("[PICKER] Clicked first incident via shadow pierce");
    }

    private void clickTopicByShadowDOM(String topicName) {
        System.out.println("[TOPIC] Clicking: '" + topicName + "'");
        WebElement target = null;

        try {
            WebElement host = new WebDriverWait(driver, Duration.ofSeconds(15))
                    .until(ExpectedConditions.presenceOfElementLocated(
                            By.cssSelector("sn-component-va-web-client")));
            target = (WebElement) js.executeScript(
                    "var sr = arguments[0].shadowRoot;" +
                    "if (!sr) return null;" +
                    "var el = sr.querySelector(\"li[data-topic-name='\" + arguments[1] + \"']\");" +
                    "if (el) return el;" +
                    "var all = sr.querySelectorAll('li, div, button');" +
                    "for (var i = 0; i < all.length; i++) {" +
                    "  if (all[i].textContent.trim() === arguments[1]) return all[i];" +
                    "}" +
                    "return null;", host, topicName);
        } catch (Exception ignored) {}

        if (target == null) {
            try {
                target = (WebElement) js.executeScript(
                        "function find(root, name) {" +
                        "  var el = root.querySelector(\"li[data-topic-name='\" + name + \"']\");" +
                        "  if (el) return el;" +
                        "  var all = root.querySelectorAll('*');" +
                        "  for (var i = 0; i < all.length; i++) {" +
                        "    if (all[i].shadowRoot) { var f = find(all[i].shadowRoot, name); if (f) return f; }" +
                        "  }" +
                        "  return null;" +
                        "}" +
                        "return find(document, arguments[0]);", topicName);
            } catch (Exception ignored) {}
        }

        if (target == null) {
            try {
                target = new WebDriverWait(driver, Duration.ofSeconds(8))
                        .until(ExpectedConditions.elementToBeClickable(
                                By.xpath("//*[contains(text(),'" + topicName + "')]")));
            } catch (Exception ignored) {}
        }

        Assert.assertNotNull(target, "[FAIL] Topic '" + topicName + "' not found.");
        try { target.click(); } catch (Exception e) { js.executeScript("arguments[0].click();", target); }
        System.out.println("[TOPIC] Clicked '" + topicName + "'");
    }

    private void clickShowMeEverything() {
        WebElement btn = null;
        try {
            btn = new WebDriverWait(driver, Duration.ofSeconds(10))
                    .until(ExpectedConditions.elementToBeClickable(By.id("all-topic-picker")));
        } catch (Exception ignored) {}

        if (btn == null) {
            try {
                WebElement host = driver.findElement(By.cssSelector("sn-chat-control-topic-picker-message"));
                btn = (WebElement) js.executeScript(
                        "var sr = arguments[0].shadowRoot;" +
                        "return sr ? sr.querySelector('#all-topic-picker') : null;", host);
            } catch (Exception ignored) {}
        }

        if (btn == null) {
            try {
                btn = (WebElement) js.executeScript(
                        "function q(r,s){var e=r.querySelector(s);if(e)return e;" +
                        "var a=r.querySelectorAll('*');" +
                        "for(var i=0;i<a.length;i++){if(a[i].shadowRoot){var f=q(a[i].shadowRoot,s);if(f)return f;}}" +
                        "return null;} return q(document,'#all-topic-picker');");
            } catch (Exception ignored) {}
        }

        Assert.assertNotNull(btn, "[FAIL] 'Show me everything' button not found");
        try { btn.click(); } catch (Exception e) { js.executeScript("arguments[0].click();", btn); }
        System.out.println("[UI] Clicked 'Show me everything'");
    }

    private void openChatIfClosed() {
        driver.switchTo().defaultContent();
        try {
            driver.findElement(By.cssSelector(
                    "button.sp-ac-btn[aria-label='Open chat window']")).click();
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
            List<WebElement> iframes = driver.findElements(By.tagName("iframe"));
            for (int i = 0; i < iframes.size(); i++) {
                try {
                    driver.switchTo().frame(i);
                    if (!driver.findElements(By.cssSelector(
                            "sn-component-va-web-client, sn-chat-control-topic-picker-message")).isEmpty()) {
                        System.out.println("[UI] VA found in iframe[" + i + "]");
                        return;
                    }
                    driver.switchTo().defaultContent();
                } catch (Exception ignored) {}
            }
        }
    }

    private String getLastBotMessage() {
        for (String css : new String[]{
                ".sn-cs-message-text", ".sn-va-bot-message-text",
                "[class*='bot-message-text']", "[data-sender='bot']"}) {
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
    
    private void endConversation() {
        try {
            driver.switchTo().defaultContent();
            WebElement endBtn = new WebDriverWait(driver, Duration.ofSeconds(10)).until(d -> {
                WebElement el = (WebElement) js.executeScript(
                    "var host = document.querySelector('sn-component-va-web-client');" +
                    "if (!host || !host.shadowRoot) return null;" +
                    "return host.shadowRoot.querySelector('div.menu-item.new-conversation-clicker');");
                return (el != null) ? el : null;
            });

            js.executeScript("arguments[0].click();", endBtn);
            System.out.println("[UI] Clicked 'End conversation' button");
            sleep(1500);
            try {
                WebElement confirmBtn = new WebDriverWait(driver, Duration.ofSeconds(5)).until(d -> {
                    WebElement el = (WebElement) js.executeScript(
                        "var host = document.querySelector('sn-component-va-web-client');" +
                        "if (!host || !host.shadowRoot) return null;" +
                        // Confirmation modal button
                        "var modal = host.shadowRoot.querySelector('[role=\"alertdialog\"]');" +
                        "if (!modal) return null;" +
                        "var btns = modal.querySelectorAll('[role=\"button\"], button');" +
                        "for (var i = 0; i < btns.length; i++) {" +
                        "  var t = btns[i].textContent.trim().toLowerCase();" +
                        "  if (t === 'end' || t === 'yes' || t === 'confirm') return btns[i];" +
                        "}" +
                        "return null;");
                    return (el != null) ? el : null;
                });
                js.executeScript("arguments[0].click();", confirmBtn);
                System.out.println("[UI] Confirmed end conversation dialog");
                sleep(1000);
            } catch (Exception e) {
                System.out.println("[UI] No confirmation dialog appeared — continuing");
            }

        } catch (Exception e) {
            System.out.println("[WARN] endConversation failed (non-fatal): " + e.getMessage());
        }
    }
}