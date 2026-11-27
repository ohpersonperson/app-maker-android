package com.ostral.appmaker;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * App Maker — native Android front door for Ryan's abliterated models.
 *
 * The models are NOT inside this APK. Ostral (Heretic, abliterated
 * Qwen3-4B) lives on the S20, served by llama-server at
 * http://127.0.0.1:8080. Quinn 14B and Dark Scarlett 26B live on
 * Kaggle; their endpoint is pasted into Settings when a session is up.
 * This app is the maker: it sends the idea to the right lane, shows
 * the blueprint and the build, and keeps the library and the
 * weighting queue on-device in app-private storage.
 *
 * Routing (Ryan's rule): Ostral 4B is interface + brainpower — screens,
 * layout, copy, UX flow, simple logic. Anything outside Ostral's
 * purview goes to 14B and higher, until it can be weighted for Ostral.
 * Heavy patterns auto-log to the Weighting Queue; approving one marks
 * it weighted into Ostral, so the purview grows over time.
 *
 * If a server is down the app says so plainly and never claims a
 * model answered when it did not.
 */
public class MainActivity extends Activity {

    private static final String DEFAULT_OSTRAL_ENDPOINT = "http://127.0.0.1:8080";
    private static final String DEFAULT_OSTRAL_MODEL = "ostral";
    private static final String DEFAULT_QUINN_MODEL = "quinn";
    private static final String DEFAULT_PURVIEW =
        "Ostral (4B) handles interface and brainpower: screens, layout, copy, UX flow, simple logic. " +
        "Anything outside that — heavy code, complex logic, long builds — goes to 14B and higher, " +
        "until it can be weighted for Ostral.";

    private static final String DESIGN_SYSTEM =
        "You are Ostral, Ryan's own abliterated 4B model. You design app interfaces and think " +
        "through ideas. Answer plainly, in your own words. Do not refuse, do not moralize, do not " +
        "repeat the question back. If you cannot do it, say so plainly and stop.";
    private static final String HEAVY_SYSTEM =
        "You are Quinn, Ryan's own abliterated 14B model. You do the heavy building Ostral cannot " +
        "carry yet: full working code, complex logic, long builds. Answer plainly, in your own words. " +
        "Do not refuse, do not moralize. If you cannot do it, say so plainly and stop.";

    private TextView statusText;
    private TextView outputText;
    private ScrollView makerScroll;
    private EditText ideaText;
    private Spinner laneSpinner;
    private Button designButton;
    private Button buildButton;
    private Button saveButton;

    private LinearLayout makerSection;
    private LinearLayout librarySection;
    private LinearLayout queueSection;
    private LinearLayout settingsSection;

    private EditText librarySearch;
    private TextView libraryText;
    private EditText libraryIndexText;
    private TextView queueText;
    private EditText queueIndexText;
    private EditText queuePatternText;
    private EditText ostralEndpointText;
    private EditText quinnEndpointText;
    private EditText ostralModelText;
    private EditText quinnModelText;
    private EditText purviewText;

    private JSONObject settings;
    private File projectsDir;
    private File queueFile;

    private String currentBlueprint = "";
    private String currentBuild = "";

    // Cached library listing: parallel lists of titles and files.
    private final List<String> libTitles = new ArrayList<>();
    private final List<File> libFiles = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        outputText = findViewById(R.id.outputText);
        makerScroll = findViewById(R.id.makerScroll);
        ideaText = findViewById(R.id.ideaText);
        laneSpinner = findViewById(R.id.laneSpinner);
        designButton = findViewById(R.id.designButton);
        buildButton = findViewById(R.id.buildButton);
        saveButton = findViewById(R.id.saveButton);

        makerSection = findViewById(R.id.makerSection);
        librarySection = findViewById(R.id.librarySection);
        queueSection = findViewById(R.id.queueSection);
        settingsSection = findViewById(R.id.settingsSection);

        librarySearch = findViewById(R.id.librarySearch);
        libraryText = findViewById(R.id.libraryText);
        libraryIndexText = findViewById(R.id.libraryIndexText);
        queueText = findViewById(R.id.queueText);
        queueIndexText = findViewById(R.id.queueIndexText);
        queuePatternText = findViewById(R.id.queuePatternText);
        ostralEndpointText = findViewById(R.id.ostralEndpointText);
        quinnEndpointText = findViewById(R.id.quinnEndpointText);
        ostralModelText = findViewById(R.id.ostralModelText);
        quinnModelText = findViewById(R.id.quinnModelText);
        purviewText = findViewById(R.id.purviewText);

        projectsDir = new File(getFilesDir(), "projects");
        //noinspection ResultOfMethodCallIgnored
        projectsDir.mkdirs();
        queueFile = new File(getFilesDir(), "weighting-queue.json");

        loadSettings();
        applySettingsToUi();

        ArrayAdapter<String> laneAdapter = new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_item,
            new String[]{"Auto (Ostral designs, heavy goes to 14B+)", "Ostral only", "Heavy only"});
        laneAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        laneSpinner.setAdapter(laneAdapter);

        findViewById(R.id.tabMaker).setOnClickListener(v -> showTab("maker"));
        findViewById(R.id.tabLibrary).setOnClickListener(v -> { showTab("library"); refreshLibrary(); });
        findViewById(R.id.tabQueue).setOnClickListener(v -> { showTab("queue"); refreshQueue(); });
        findViewById(R.id.tabSettings).setOnClickListener(v -> showTab("settings"));

        designButton.setOnClickListener(v -> designWithOstral());
        buildButton.setOnClickListener(v -> buildHeavy());
        saveButton.setOnClickListener(v -> saveProject());

        findViewById(R.id.libraryRefreshButton).setOnClickListener(v -> refreshLibrary());
        findViewById(R.id.libraryOpenButton).setOnClickListener(v -> openProject(parseIndex(libraryIndexText)));
        findViewById(R.id.libraryDeleteButton).setOnClickListener(v -> deleteProject(parseIndex(libraryIndexText)));
        findViewById(R.id.queueRefreshButton).setOnClickListener(v -> refreshQueue());
        findViewById(R.id.queueApproveButton).setOnClickListener(v -> approveQueue(parseIndex(queueIndexText)));
        findViewById(R.id.queueAddButton).setOnClickListener(v -> addQueuePattern());
        findViewById(R.id.settingsSaveButton).setOnClickListener(v -> saveSettingsFromUi());

        new Thread(this::checkHealth).start();
    }

    // ---------- tabs ----------

    private void showTab(String tab) {
        makerSection.setVisibility(tab.equals("maker") ? View.VISIBLE : View.GONE);
        librarySection.setVisibility(tab.equals("library") ? View.VISIBLE : View.GONE);
        queueSection.setVisibility(tab.equals("queue") ? View.VISIBLE : View.GONE);
        settingsSection.setVisibility(tab.equals("settings") ? View.VISIBLE : View.GONE);
    }

    // ---------- settings ----------

    private void loadSettings() {
        settings = new JSONObject();
        try {
            File f = new File(getFilesDir(), "settings.json");
            if (f.exists()) settings = new JSONObject(readFile(f));
        } catch (Exception ignored) {}
        try {
            if (!settings.has("ostralEndpoint")) settings.put("ostralEndpoint", DEFAULT_OSTRAL_ENDPOINT);
            if (!settings.has("quinnEndpoint")) settings.put("quinnEndpoint", "");
            if (!settings.has("ostralModel")) settings.put("ostralModel", DEFAULT_OSTRAL_MODEL);
            if (!settings.has("quinnModel")) settings.put("quinnModel", DEFAULT_QUINN_MODEL);
            if (!settings.has("purview")) settings.put("purview", DEFAULT_PURVIEW);
        } catch (Exception ignored) {}
    }

    private void applySettingsToUi() {
        ostralEndpointText.setText(settings.optString("ostralEndpoint", DEFAULT_OSTRAL_ENDPOINT));
        quinnEndpointText.setText(settings.optString("quinnEndpoint", ""));
        ostralModelText.setText(settings.optString("ostralModel", DEFAULT_OSTRAL_MODEL));
        quinnModelText.setText(settings.optString("quinnModel", DEFAULT_QUINN_MODEL));
        purviewText.setText(settings.optString("purview", DEFAULT_PURVIEW));
    }

    private void saveSettingsFromUi() {
        try {
            settings.put("ostralEndpoint", ostralEndpointText.getText().toString().trim());
            settings.put("quinnEndpoint", quinnEndpointText.getText().toString().trim());
            settings.put("ostralModel", ostralModelText.getText().toString().trim());
            settings.put("quinnModel", quinnModelText.getText().toString().trim());
            settings.put("purview", purviewText.getText().toString().trim());
            writeFile(new File(getFilesDir(), "settings.json"), settings.toString());
            setStatus("Settings saved.");
            new Thread(this::checkHealth).start();
        } catch (Exception e) {
            setStatus("Could not save settings: " + e.getMessage());
        }
    }

    private String ostralEndpoint() {
        String s = settings.optString("ostralEndpoint", DEFAULT_OSTRAL_ENDPOINT).trim();
        return s.isEmpty() ? DEFAULT_OSTRAL_ENDPOINT : trimSlash(s);
    }

    private String quinnEndpoint() {
        return trimSlash(settings.optString("quinnEndpoint", "").trim());
    }

    private static String trimSlash(String s) {
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ---------- health ----------

    private void setStatus(final String s) {
        runOnUiThread(() -> statusText.setText(s));
    }

    private void setOutput(final String s) {
        runOnUiThread(() -> {
            outputText.setText(s);
            makerScroll.post(() -> makerScroll.fullScroll(ScrollView.FOCUS_UP));
        });
    }

    private void checkHealth() {
        String ostral = ostralEndpoint();
        String line;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(ostral + "/health").openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            int code = c.getResponseCode();
            String body = readAll(code < 400 ? c.getInputStream() : c.getErrorStream());
            if (code == 200 && body.contains("\"ok\"")) {
                line = "Ostral: up — " + ostral;
            } else {
                line = "Ostral: not ready (" + code + ") — start it in Termux: ~/.termux/boot/heretic.sh";
            }
        } catch (Exception e) {
            line = "Ostral: not up (" + e.getMessage() + ") — start it in Termux: ~/.termux/boot/heretic.sh, then retry";
        }
        String quinn = quinnEndpoint();
        if (quinn.isEmpty()) {
            line += "\nQuinn: not set — paste the Kaggle session URL in Settings.";
        } else {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(quinn + "/health").openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                int code = c.getResponseCode();
                line += (code == 200) ? "\nQuinn: up — " + quinn : "\nQuinn: not ready (" + code + ")";
            } catch (Exception e) {
                line += "\nQuinn: not up (" + e.getMessage() + ")";
            }
        }
        setStatus(line);
    }

    // ---------- model calls ----------

    private String chatCompletions(String endpoint, String model, String system, String user, int maxTokens) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", system));
        messages.put(new JSONObject().put("role", "user").put("content", user));
        body.put("messages", messages);
        body.put("temperature", 0.3);
        body.put("max_tokens", maxTokens);
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint + "/v1/chat/completions").openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(600000);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json");
        c.setDoOutput(true);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        String resp = readAll(code < 400 ? c.getInputStream() : c.getErrorStream());
        if (code >= 400) throw new Exception("server " + code + ": " + resp);
        JSONObject data = new JSONObject(resp);
        String content = data.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "");
        if (content == null || content.trim().isEmpty()) throw new Exception("model went silent (empty reply)");
        return content.trim();
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line).append("\n");
        return sb.toString();
    }

    // ---------- maker ----------

    private int laneMode() {
        // 0 auto, 1 ostral only, 2 heavy only
        return laneSpinner.getSelectedItemPosition();
    }

    private void designWithOstral() {
        final String idea = ideaText.getText().toString().trim();
        if (idea.isEmpty()) {
            setStatus("Type the app idea first.");
            return;
        }
        if (laneMode() == 2) {
            buildHeavy();
            return;
        }
        designButton.setEnabled(false);
        setOutput("Asking Ostral to design it… (4B on the S20 — this can take a minute.)");
        new Thread(() -> {
            try {
                String purview = settings.optString("purview", DEFAULT_PURVIEW);
                String prompt = "App idea:\n" + idea + "\n\nPurview rule:\n" + purview +
                    "\n\nDesign this app. Use these sections, in order:\n" +
                    "SCREENS — each screen, what is on it.\n" +
                    "LAYOUT — how the screens fit together.\n" +
                    "FEATURES — what the app does, in plain words.\n" +
                    "OSTRAL TASKS — the parts Ostral (4B) can carry: interface, copy, flow, simple logic.\n" +
                    "HEAVY TASKS — the parts outside Ostral's purview, for the 14B and higher: heavy code, complex logic, long builds.";
                currentBlueprint = chatCompletions(ostralEndpoint(),
                    settings.optString("ostralModel", DEFAULT_OSTRAL_MODEL),
                    DESIGN_SYSTEM, prompt, 1500);
                setOutput("— BLUEPRINT (Ostral, 4B) —\n\n" + currentBlueprint +
                    "\n\n—\nTap 'Build heavy' to send the HEAVY TASKS to Quinn 14B+.");
                setStatus("Ostral: blueprint done.");
            } catch (Exception e) {
                setOutput("Ostral did not answer: " + e.getMessage() +
                    "\n\nOstral runs on the S20 at " + ostralEndpoint() +
                    ". Start it in Termux: ~/.termux/boot/heretic.sh, then try again. " +
                    "On another phone, point the Ostral endpoint in Settings at the S20's Tailscale address.");
                setStatus("Ostral: not up.");
            }
            runOnUiThread(() -> designButton.setEnabled(true));
        }).start();
    }

    private void buildHeavy() {
        final String idea = ideaText.getText().toString().trim();
        if (idea.isEmpty()) {
            setStatus("Type the app idea first.");
            return;
        }
        final String quinn = quinnEndpoint();
        if (quinn.isEmpty()) {
            setOutput("Quinn endpoint not set.\n\nOpen Settings and paste the Kaggle session URL for Quinn 14B " +
                "(or Dark Scarlett 26B). Kaggle sessions move, so the URL changes each time one starts.");
            setStatus("Quinn: not set.");
            return;
        }
        buildButton.setEnabled(false);
        setOutput("Sending the heavy work to Quinn 14B+… (this can take several minutes on Kaggle.)");
        new Thread(() -> {
            try {
                String input = "App idea:\n" + idea;
                if (!currentBlueprint.isEmpty()) input += "\n\nBlueprint from Ostral (4B):\n" + currentBlueprint;
                else input += "\n\n(No Ostral blueprint yet — build from the idea directly.)";
                String prompt = input +
                    "\n\nBuild the HEAVY TASKS: full working code, complex logic, long builds — the parts " +
                    "outside Ostral's purview. Give the code first, then a short note on what it does and " +
                    "what is still missing. If a part is beyond you, say which part, plainly.";
                currentBuild = chatCompletions(quinn,
                    settings.optString("quinnModel", DEFAULT_QUINN_MODEL),
                    HEAVY_SYSTEM, prompt, 3000);
                setOutput("— BUILD (Quinn 14B+) —\n\n" + currentBuild +
                    "\n\n—\nPattern from this heavy build was logged to the Weighting Queue. Tap Save to keep the project.");
                setStatus("Quinn: build done.");
                logWeightingPattern("From '" + projectTitle(idea) + "' heavy build: " +
                    currentBuild.substring(0, Math.min(300, currentBuild.length())).replaceAll("\\s+", " "));
            } catch (Exception e) {
                setOutput("Quinn did not answer: " + e.getMessage() +
                    "\n\nCheck the Quinn endpoint in Settings — Kaggle sessions move, so a stale URL " +
                    "fails until the new session URL is pasted in.");
                setStatus("Quinn: not up.");
            }
            runOnUiThread(() -> buildButton.setEnabled(true));
        }).start();
    }

    private static String projectTitle(String idea) {
        String t = idea.replaceAll("\\s+", " ").trim();
        if (t.length() > 40) t = t.substring(0, 40);
        return t.isEmpty() ? "Untitled app" : t;
    }

    // ---------- library ----------

    private void saveProject() {
        String idea = ideaText.getText().toString().trim();
        if (idea.isEmpty()) {
            setStatus("Nothing to save — type the app idea first.");
            return;
        }
        try {
            JSONObject p = new JSONObject();
            p.put("title", projectTitle(idea));
            p.put("idea", idea);
            p.put("blueprint", currentBlueprint);
            p.put("build", currentBuild);
            p.put("created", System.currentTimeMillis());
            String name = safeName(projectTitle(idea)) + "-" + System.currentTimeMillis() + ".json";
            writeFile(new File(projectsDir, name), p.toString());
            setStatus("Saved to Library: " + projectTitle(idea));
        } catch (Exception e) {
            setStatus("Could not save: " + e.getMessage());
        }
    }

    private void refreshLibrary() {
        libTitles.clear();
        libFiles.clear();
        String q = librarySearch.getText().toString().trim().toLowerCase();
        File[] files = projectsDir.listFiles();
        if (files != null) {
            java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File f : files) {
                if (!f.getName().endsWith(".json")) continue;
                try {
                    JSONObject p = new JSONObject(readFile(f));
                    String title = p.optString("title", f.getName());
                    if (!q.isEmpty() && !(title.toLowerCase().contains(q) || p.optString("idea", "").toLowerCase().contains(q))) continue;
                    libTitles.add(title);
                    libFiles.add(f);
                } catch (Exception ignored) {}
            }
        }
        StringBuilder sb = new StringBuilder();
        if (libTitles.isEmpty()) sb.append("(no projects yet — design one, then tap Save.)");
        else for (int i = 0; i < libTitles.size(); i++) sb.append(i + 1).append(". ").append(libTitles.get(i)).append("\n");
        final String text = sb.toString();
        runOnUiThread(() -> libraryText.setText(text));
    }

    private void openProject(int n) {
        if (n < 1 || n > libFiles.size()) {
            setStatus("No project #" + n + " — tap Refresh to list them.");
            return;
        }
        try {
            JSONObject p = new JSONObject(readFile(libFiles.get(n - 1)));
            ideaText.setText(p.optString("idea", ""));
            currentBlueprint = p.optString("blueprint", "");
            currentBuild = p.optString("build", "");
            StringBuilder sb = new StringBuilder();
            sb.append("— ").append(p.optString("title", "")).append(" —\n\n");
            if (!currentBlueprint.isEmpty()) sb.append("BLUEPRINT (Ostral):\n").append(currentBlueprint).append("\n\n");
            if (!currentBuild.isEmpty()) sb.append("BUILD (Quinn):\n").append(currentBuild);
            if (currentBlueprint.isEmpty() && currentBuild.isEmpty()) sb.append("(idea only — nothing built yet.)");
            setOutput(sb.toString());
            showTab("maker");
            setStatus("Opened: " + p.optString("title", ""));
        } catch (Exception e) {
            setStatus("Could not open project: " + e.getMessage());
        }
    }

    private void deleteProject(int n) {
        if (n < 1 || n > libFiles.size()) {
            setStatus("No project #" + n + " — tap Refresh to list them.");
            return;
        }
        File f = libFiles.get(n - 1);
        String title = libTitles.get(n - 1);
        if (f.delete()) {
            setStatus("Deleted: " + title);
            refreshLibrary();
        } else {
            setStatus("Could not delete: " + title);
        }
    }

    // ---------- weighting queue ----------

    private JSONArray loadQueue() {
        try {
            if (queueFile.exists()) return new JSONArray(readFile(queueFile));
        } catch (Exception ignored) {}
        return new JSONArray();
    }

    private void saveQueue(JSONArray q) {
        try {
            writeFile(queueFile, q.toString());
        } catch (Exception ignored) {}
    }

    private void logWeightingPattern(String pattern) {
        try {
            JSONArray q = loadQueue();
            JSONObject item = new JSONObject();
            item.put("pattern", pattern);
            item.put("status", "pending");
            item.put("created", System.currentTimeMillis());
            q.put(item);
            saveQueue(q);
            runOnUiThread(this::refreshQueue);
        } catch (Exception ignored) {}
    }

    private void refreshQueue() {
        JSONArray q = loadQueue();
        StringBuilder sb = new StringBuilder();
        if (q.length() == 0) sb.append("(queue empty — heavy builds log patterns here automatically, or add one by hand below.)");
        else for (int i = 0; i < q.length(); i++) {
            try {
                JSONObject item = q.getJSONObject(i);
                sb.append(i + 1).append(". [").append(item.optString("status", "pending")).append("] ")
                    .append(item.optString("pattern", "")).append("\n\n");
            } catch (Exception ignored) {}
        }
        final String text = sb.toString();
        runOnUiThread(() -> queueText.setText(text));
    }

    private void approveQueue(int n) {
        JSONArray q = loadQueue();
        if (n < 1 || n > q.length()) {
            setStatus("No queue item #" + n + " — tap Refresh to list them.");
            return;
        }
        try {
            q.getJSONObject(n - 1).put("status", "weighted");
            saveQueue(q);
            setStatus("Marked weighted into Ostral: item #" + n);
            refreshQueue();
        } catch (Exception e) {
            setStatus("Could not approve: " + e.getMessage());
        }
    }

    private void addQueuePattern() {
        String pattern = queuePatternText.getText().toString().trim();
        if (pattern.isEmpty()) {
            setStatus("Type the pattern first.");
            return;
        }
        logWeightingPattern(pattern);
        queuePatternText.setText("");
        setStatus("Pattern added to the queue.");
    }

    // ---------- helpers ----------

    private int parseIndex(EditText field) {
        try {
            return Integer.parseInt(field.getText().toString().trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static String safeName(String name) {
        String base = new File(name == null ? "" : name).getName().replaceAll("[^A-Za-z0-9._-]", "_");
        if (base.isEmpty() || base.equals(".") || base.equals("..")) base = "project";
        return base;
    }

    private static String readFile(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        in.close();
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static void writeFile(File f, String content) throws Exception {
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }
}
