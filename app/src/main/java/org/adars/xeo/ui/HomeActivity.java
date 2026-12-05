package org.adars.xeo.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.switchmaterial.SwitchMaterial;

import org.adars.xeo.BuildConfig;
import org.adars.xeo.R;
import org.adars.xeo.emulator.EmulatorActivity;
import org.adars.xeo.emulator.WindowedAppActivity;
import org.adars.xeo.utils.CrashReport;
import org.adars.xeo.utils.PathUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Tela inicial do Tiger X360.
 *
 * <p>Aba "Jogo": cartão do jogo escolhido (Escolher jogo / Jogar), cartão de
 * desempenho (resolução, limite de FPS e VSync), cartão com o arquivo do jogo
 * (Trocar) e cartão de créditos.
 *
 * <p>Aba "Ajustes": abrir o jogo direto ao iniciar, acesso aos arquivos,
 * biblioteca completa, ajustes avançados e licenças de código aberto.
 *
 * <p>O jogo NUNCA vai dentro do APK: o usuário escolhe a própria cópia que
 * está guardada no celular, e o app só lembra onde ela está.
 */
public class HomeActivity extends AppCompatActivity {

    // Nomes das preferências salvas no celular.
    private static final String PREFS = "tiger_home";
    private static final String KEY_GAME_URI = "game_uri";
    private static final String KEY_GAME_NAME = "game_name";
    private static final String KEY_RES_SCALE = "res_scale";
    private static final String KEY_FPS_LIMIT = "fps_limit";
    private static final String KEY_VSYNC = "vsync";
    private static final String KEY_AUTOSTART = "autostart";
    /** Fica "true" enquanto o jogo está aberto. Se o app abrir e isso ainda
     *  estiver "true", é porque o jogo fechou sozinho (crash) da última vez. */
    private static final String KEY_GAME_RUNNING = "game_running";

    // Opções que o usuário pode escolher tocando nos círculos.
    private static final int[] RES_SCALES = {1, 2, 3};
    private static final String[] RES_LABELS = {"720p", "1440p", "4K"};
    private static final int[] FPS_LIMITS = {30, 60, 0};

    private SharedPreferences mPrefs;

    private TextView mTabGame;
    private TextView mTabSettings;
    private View mPageGame;
    private View mPageSettings;

    private TextView mGameTitle;
    private TextView mGameSummary;
    private TextView mFolderText;
    private MaterialButton mBtnMain;
    private MaterialButton mBtnFolder;

    private View mStatRes;
    private View mStatFps;
    private View mStatVsync;

    /** Seletor de arquivo do Android, para o usuário escolher o jogo. */
    private final ActivityResultLauncher<Uri> mPickGame =
            registerForActivityResult(
                    new ActivityResultContracts.OpenDocumentTree(),
                    this::onGameFolderPicked);

    // -------------------------------------------------------------------------
    // Ciclo de vida
    // -------------------------------------------------------------------------

    @Override
    protected void onCreate(@Nullable final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);
        mPrefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        mTabGame = findViewById(R.id.tab_game);
        mTabSettings = findViewById(R.id.tab_settings);
        mPageGame = findViewById(R.id.page_game);
        mPageSettings = findViewById(R.id.page_settings);
        mTabGame.setOnClickListener(v -> showTab(true));
        mTabSettings.setOnClickListener(v -> showTab(false));

        mGameTitle = findViewById(R.id.game_title);
        mGameSummary = findViewById(R.id.game_summary);
        mFolderText = findViewById(R.id.folder_text);
        mBtnMain = findViewById(R.id.btn_main);
        mBtnFolder = findViewById(R.id.btn_folder);
        mBtnMain.setOnClickListener(v -> {
            if (hasGame()) {
                launchGame();
            } else {
                pickGame();
            }
        });
        mBtnFolder.setOnClickListener(v -> pickGame());

        mStatRes = findViewById(R.id.stat_resolution);
        mStatFps = findViewById(R.id.stat_fps);
        mStatVsync = findViewById(R.id.stat_vsync);
        mStatRes.setOnClickListener(v -> cycleResolution());
        mStatFps.setOnClickListener(v -> cycleFps());
        mStatVsync.setOnClickListener(v -> {
            mPrefs.edit().putBoolean(KEY_VSYNC, !mPrefs.getBoolean(KEY_VSYNC, true)).apply();
            refresh();
        });

        setupSettingsTab();
        showTab(true);
        refresh();

        // Proteção: se o jogo fechou sozinho da última vez, NÃO abre direto de novo
        // (senão o app fica fechando toda vez que abre) e oferece o relatório de erro.
        final boolean crashedLastTime = mPrefs.getBoolean(KEY_GAME_RUNNING, false);
        if (crashedLastTime) {
            mPrefs.edit().putBoolean(KEY_GAME_RUNNING, false).commit();
            if (savedInstanceState == null) showCrashDialog();
        }

        // Lançamento direto: se o usuário ligou a opção e já escolheu um jogo,
        // abre o jogo assim que o app é aberto (só na primeira vez, não ao girar a tela).
        if (savedInstanceState == null
                && !crashedLastTime
                && mPrefs.getBoolean(KEY_AUTOSTART, BuildConfig.TIGER_AUTOSTART_PADRAO)
                && hasGame()) {
            launchGame();
        }
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Voltamos do jogo sem o app morrer: o jogo fechou normalmente.
        mPrefs.edit().putBoolean(KEY_GAME_RUNNING, false).apply();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    // -------------------------------------------------------------------------
    // Abas
    // -------------------------------------------------------------------------

    private void showTab(final boolean game) {
        mPageGame.setVisibility(game ? View.VISIBLE : View.GONE);
        mPageSettings.setVisibility(game ? View.GONE : View.VISIBLE);
        final int on = ContextCompat.getColor(this, R.color.tiger_text);
        final int off = ContextCompat.getColor(this, R.color.tiger_text_muted);
        mTabGame.setTextColor(game ? on : off);
        mTabSettings.setTextColor(game ? off : on);
    }

    private void setupSettingsTab() {
        final SwitchMaterial autostart = findViewById(R.id.switch_autostart);
        autostart.setChecked(mPrefs.getBoolean(KEY_AUTOSTART, BuildConfig.TIGER_AUTOSTART_PADRAO));
        autostart.setOnCheckedChangeListener((b, checked) ->
                mPrefs.edit().putBoolean(KEY_AUTOSTART, checked).apply());

        findViewById(R.id.btn_storage).setOnClickListener(v -> requestStorageAccess(true));
        findViewById(R.id.btn_library).setOnClickListener(v ->
                startActivity(new Intent(this, MainActivity.class)));
        findViewById(R.id.btn_advanced).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.btn_licenses).setOnClickListener(v -> showLicenses());
        findViewById(R.id.btn_report).setOnClickListener(v -> shareReport(null));

        final TextView version = findViewById(R.id.version_text);
        version.setText(getString(R.string.tiger_version_fmt, BuildConfig.VERSION_NAME + " (" + BuildConfig.TIGER_COMMIT + ")"));
    }

    // -------------------------------------------------------------------------
    // Atualiza a tela com o que está salvo
    // -------------------------------------------------------------------------

    private void refresh() {
        final int resIndex = indexOf(RES_SCALES, mPrefs.getInt(KEY_RES_SCALE, 1));
        final int fpsIndex = indexOf(FPS_LIMITS, mPrefs.getInt(KEY_FPS_LIMIT, 60));
        final boolean vsync = mPrefs.getBoolean(KEY_VSYNC, true);

        final String resLabel = RES_LABELS[resIndex];
        final String fpsLabel = FPS_LIMITS[fpsIndex] == 0
                ? getString(R.string.tiger_unlimited)
                : String.valueOf(FPS_LIMITS[fpsIndex]);
        final String vsyncLabel = getString(vsync ? R.string.tiger_on : R.string.tiger_off);

        bindStat(mStatRes, resLabel, getString(R.string.tiger_stat_resolution),
                (resIndex + 1) * 100 / RES_SCALES.length, R.color.tiger_yellow);
        bindStat(mStatFps, fpsLabel, getString(R.string.tiger_stat_fps),
                (fpsIndex + 1) * 100 / FPS_LIMITS.length, R.color.tiger_cyan);
        bindStat(mStatVsync, vsyncLabel, getString(R.string.tiger_stat_vsync),
                vsync ? 100 : 8, R.color.tiger_orange);

        if (hasGame()) {
            mGameTitle.setText(mPrefs.getString(KEY_GAME_NAME, ""));
            mGameSummary.setText(getString(R.string.tiger_summary_fmt,
                    resLabel, FPS_LIMITS[fpsIndex] == 0 ? fpsLabel : fpsLabel + " FPS",
                    vsyncLabel));
            mBtnMain.setText(R.string.tiger_btn_play);
            final Uri uri = Uri.parse(mPrefs.getString(KEY_GAME_URI, ""));
            final String path = PathUtils.uriToNativePath(this, uri);
            mFolderText.setText(path != null && !path.startsWith("/proc/") ? path : uri.toString());
        } else {
            mGameTitle.setText(getString(R.string.tiger_no_game, getString(R.string.tiger_game_label)));
            mGameSummary.setText(getString(R.string.tiger_no_game_summary, getString(R.string.tiger_game_label)));
            mBtnMain.setText(R.string.tiger_btn_pick);
            mFolderText.setText(R.string.tiger_folder_none);
        }
        mBtnFolder.setText(hasGame() ? R.string.tiger_btn_change : R.string.tiger_btn_pick);
    }

    private void bindStat(final View stat, final String value, final String label,
                          final int progress, final int colorRes) {
        ((TextView) stat.findViewById(R.id.stat_value)).setText(value);
        ((TextView) stat.findViewById(R.id.stat_label)).setText(label);
        final CircularProgressIndicator ring = stat.findViewById(R.id.stat_ring);
        ring.setIndicatorColor(ContextCompat.getColor(this, colorRes));
        ring.setProgressCompat(progress, true);
    }

    private void cycleResolution() {
        final int i = indexOf(RES_SCALES, mPrefs.getInt(KEY_RES_SCALE, 1));
        mPrefs.edit().putInt(KEY_RES_SCALE, RES_SCALES[(i + 1) % RES_SCALES.length]).apply();
        refresh();
    }

    private void cycleFps() {
        final int i = indexOf(FPS_LIMITS, mPrefs.getInt(KEY_FPS_LIMIT, 60));
        mPrefs.edit().putInt(KEY_FPS_LIMIT, FPS_LIMITS[(i + 1) % FPS_LIMITS.length]).apply();
        refresh();
    }

    private static int indexOf(final int[] values, final int value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == value) return i;
        }
        return 0;
    }

    // -------------------------------------------------------------------------
    // Escolher e abrir o jogo
    // -------------------------------------------------------------------------

    private boolean hasGame() {
        return !mPrefs.getString(KEY_GAME_URI, "").isEmpty();
    }

    private void pickGame() {
        requestStorageAccess(false);
        // O usuário escolhe a PASTA do jogo (onde está o default.xex ou a .iso).
        // Assim o emulador recebe um caminho de verdade e consegue ler todos os
        // outros arquivos do jogo que ficam nessa pasta.
        mPickGame.launch(null);
    }

    private void onGameFolderPicked(@Nullable final Uri treeUri) {
        if (treeUri == null) return;
        final File folder = treeUriToFolder(treeUri);
        if (folder == null || !folder.isDirectory()) {
            Toast.makeText(this, R.string.tiger_folder_unsupported, Toast.LENGTH_LONG).show();
            return;
        }
        final File game = findGameFile(folder);
        if (game == null) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.tiger_game_missing)
                    .setMessage(getString(R.string.tiger_folder_no_game, folder.getAbsolutePath()))
                    .setPositiveButton(R.string.tiger_btn_change, (d, w) -> pickGame())
                    .setNegativeButton(R.string.tiger_close, null)
                    .show();
            return;
        }
        mPrefs.edit()
                .putString(KEY_GAME_URI, Uri.fromFile(game).toString())
                .putString(KEY_GAME_NAME, folder.getName())
                .apply();
        refresh();
    }

    /**
     * Converte a pasta escolhida no seletor do Android num caminho de verdade.
     * Ex.: "primary:Download/PES 2013" vira "/storage/emulated/0/Download/PES 2013";
     * num cartão SD, "1234-ABCD:Jogos" vira "/storage/1234-ABCD/Jogos".
     */
    @Nullable
    private static File treeUriToFolder(@NonNull final Uri treeUri) {
        final String docId;
        try {
            docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri);
        } catch (final IllegalArgumentException e) {
            return null;
        }
        if (docId == null) return null;
        if (docId.startsWith("raw:")) return new File(docId.substring(4));
        final int colon = docId.indexOf(':');
        if (colon < 0) return null;
        final String volume = docId.substring(0, colon);
        final String rel = docId.substring(colon + 1);
        final File base = "primary".equalsIgnoreCase(volume)
                ? Environment.getExternalStorageDirectory()
                : new File("/storage/" + volume);
        return rel.isEmpty() ? base : new File(base, rel);
    }

    /** Procura o arquivo do jogo na pasta: default.xex, ou uma .iso/.xex/.zar. */
    @Nullable
    private static File findGameFile(@NonNull final File folder) {
        final File xex = new File(folder, "default.xex");
        if (xex.isFile()) return xex;
        final File[] files = folder.listFiles();
        if (files == null) return null;
        for (final String ext : new String[]{".iso", ".zar", ".xex"}) {
            for (final File f : files) {
                if (f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(ext)) {
                    return f;
                }
            }
        }
        // Um nível abaixo (ex.: a pasta escolhida tem uma subpasta com o jogo).
        for (final File f : files) {
            if (f.isDirectory()) {
                final File sub = new File(f, "default.xex");
                if (sub.isFile()) return sub;
            }
        }
        return null;
    }

    /** Transforma "Meu Jogo (USA).iso" em "Meu Jogo (USA)". */
    @NonNull
    private String prettyName(@NonNull final Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (final Exception ignored) {
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) return "Jogo";
        final int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        final int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private void launchGame() {
        final Uri uri = Uri.parse(mPrefs.getString(KEY_GAME_URI, ""));
        final String path = PathUtils.uriToNativePath(this, uri);
        if (path == null) {
            Toast.makeText(this, R.string.tiger_game_missing, Toast.LENGTH_LONG).show();
            return;
        }
        // Sem "acesso a todos os arquivos" o Xenia não consegue ler o jogo pelo caminho.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && !Environment.isExternalStorageManager()
                && path.startsWith("/storage/")) {
            requestStorageAccess(false);
            return;
        }
        if (!path.startsWith("/proc/")) {
            final File file = new File(path);
            if (!file.exists() || !file.canRead()) {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.tiger_game_missing)
                        .setMessage(getString(R.string.tiger_game_unreadable, path))
                        .setPositiveButton(R.string.tiger_btn_change, (d, w) -> pickGame())
                        .setNegativeButton(R.string.tiger_close, null)
                        .show();
                return;
            }
        }

        // Estes nomes são as "cvars" (configurações) do Xenia.
        final int scale = mPrefs.getInt(KEY_RES_SCALE, 1);
        final Bundle cvars = new Bundle();
        cvars.putString("target", path);
        cvars.putInt("draw_resolution_scale_x", scale);
        cvars.putInt("draw_resolution_scale_y", scale);
        cvars.putLong("framerate_limit", mPrefs.getInt(KEY_FPS_LIMIT, 60));
        cvars.putBoolean("vsync", mPrefs.getBoolean(KEY_VSYNC, true));

        final Intent intent = new Intent(this, EmulatorActivity.class);
        intent.setData(uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.putExtra(WindowedAppActivity.EXTRA_CVARS, cvars);
        intent.putExtra("game_uri", uri.toString());
        // Marca que o jogo está aberto (commit = grava na hora, antes de um possível crash).
        mPrefs.edit().putBoolean(KEY_GAME_RUNNING, true).commit();
        startActivity(intent);
    }

    // -------------------------------------------------------------------------
    // Relatório de erro (quando o jogo fecha sozinho)
    // -------------------------------------------------------------------------

    private void showCrashDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.tiger_crash_title)
                .setMessage(R.string.tiger_crash_message)
                .setPositiveButton(R.string.tiger_crash_send, (d, w) ->
                        shareReport("O jogo fechou sozinho na última vez que foi aberto."))
                .setNegativeButton(R.string.tiger_close, null)
                .show();
    }

    /** Gera o relatório (em segundo plano) e abre o "Compartilhar" do Android. */
    private void shareReport(@Nullable final String extraInfo) {
        Toast.makeText(this, R.string.tiger_report_making, Toast.LENGTH_SHORT).show();
        final String info = (extraInfo != null ? extraInfo + "\n" : "")
                + "Jogo: " + mPrefs.getString(KEY_GAME_NAME, "(nenhum)")
                + "\nResolução x" + mPrefs.getInt(KEY_RES_SCALE, 1)
                + " | FPS " + mPrefs.getInt(KEY_FPS_LIMIT, 60)
                + " | VSync " + mPrefs.getBoolean(KEY_VSYNC, true)
                + " | Acesso a arquivos " + (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                        || Environment.isExternalStorageManager());
        new Thread(() -> {
            final File report = CrashReport.write(getApplicationContext(), info);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (report == null) {
                    Toast.makeText(this, R.string.tiger_report_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                final Uri uri = FileProvider.getUriForFile(
                        this, getPackageName() + ".fileprovider", report);
                final Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.putExtra(Intent.EXTRA_SUBJECT, report.getName());
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, getString(R.string.tiger_crash_send)));
            });
        }, "tiger-relatorio").start();
    }

    // -------------------------------------------------------------------------
    // Acesso aos arquivos (Android 11+)
    // -------------------------------------------------------------------------

    /**
     * O Xenia lê o arquivo do jogo pelo caminho (ex.: /storage/emulated/0/Download/jogo.iso).
     * A partir do Android 11 isso exige a permissão "Acesso a todos os arquivos".
     */
    private void requestStorageAccess(final boolean fromButton) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        if (Environment.isExternalStorageManager()) {
            if (fromButton) {
                Toast.makeText(this, R.string.tiger_storage_ok, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        Toast.makeText(this, R.string.tiger_storage_needed, Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (final ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    // -------------------------------------------------------------------------
    // Licenças de código aberto (assets/licenses.txt)
    // -------------------------------------------------------------------------

    private void showLicenses() {
        final StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getAssets().open("licenses.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) text.append(line).append('\n');
        } catch (final IOException e) {
            text.append("licenses.txt não encontrado.");
        }
        final TextView view = new TextView(this);
        view.setText(text);
        view.setTextIsSelectable(true);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        view.setTypeface(android.graphics.Typeface.MONOSPACE);
        final int pad = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 16, getResources().getDisplayMetrics());
        view.setPadding(pad, pad, pad, pad);
        final ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new AlertDialog.Builder(this)
                .setTitle(R.string.tiger_set_licenses)
                .setView(scroll)
                .setPositiveButton(R.string.tiger_close, null)
                .show();
    }
}
