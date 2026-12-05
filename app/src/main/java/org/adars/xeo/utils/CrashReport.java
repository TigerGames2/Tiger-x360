package org.adars.xeo.utils;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.adars.xeo.BuildConfig;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Monta um "relatório de erro" para quando o jogo fecha sozinho.
 *
 * <p>Junta três coisas num arquivo de texto:
 * <ul>
 *   <li>informações do celular e do app;</li>
 *   <li>o motivo do último fechamento que o próprio Android guarda (Android 11+);</li>
 *   <li>o "logcat" do app: as mensagens que o app e o Xenia escreveram, incluindo
 *       a última falha. Um app pode ler o próprio logcat sem permissão especial.</li>
 * </ul>
 * O usuário pode então compartilhar esse arquivo (WhatsApp, e-mail, etc.).
 */
public final class CrashReport {

    private CrashReport() {}

    /** Gera o relatório e devolve o arquivo, ou null se não deu para gravar. */
    @Nullable
    public static File write(@NonNull final Context context, @Nullable final String extraInfo) {
        final File dir = new File(context.getCacheDir(), "relatorios");
        if (!dir.exists() && !dir.mkdirs()) return null;
        final String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        final File out = new File(dir, "relatorio-" + stamp + ".txt");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8)) {
            w.write("=== Relatório de erro ===\n");
            w.write("App: " + BuildConfig.APPLICATION_ID + " " + BuildConfig.VERSION_NAME
                    + " (jogo: " + BuildConfig.TIGER_JOGO + ", build " + BuildConfig.TIGER_COMMIT + ")\n");
            w.write("Celular: " + Build.MANUFACTURER + " " + Build.MODEL
                    + " | Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n");
            w.write("Processador: " + String.join(", ", Build.SUPPORTED_ABIS) + "\n");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                w.write("Chip: " + Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL + "\n");
            }
            if (extraInfo != null) w.write(extraInfo + "\n");
            w.write("\n=== Últimos fechamentos do app ===\n");
            writeExitReasons(context, w);
            w.write("\n=== Logcat do app ===\n");
            writeLogcat(w);
        } catch (final IOException e) {
            return null;
        }
        return out;
    }

    private static void writeExitReasons(@NonNull final Context context, @NonNull final Writer w)
            throws IOException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            w.write("(disponível só no Android 11 ou mais novo)\n");
            return;
        }
        final ActivityManager am =
                (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        final List<ApplicationExitInfo> infos =
                am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5);
        final SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US);
        for (final ApplicationExitInfo info : infos) {
            w.write(fmt.format(new Date(info.getTimestamp()))
                    + " | motivo=" + reasonName(info.getReason())
                    + " | status=" + info.getStatus()
                    + " | " + info.getDescription() + "\n");
        }
    }

    @NonNull
    private static String reasonName(final int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_CRASH: return "CRASH_JAVA";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVO";
            case ApplicationExitInfo.REASON_ANR: return "TRAVOU_ANR";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "SEM_MEMORIA";
            case ApplicationExitInfo.REASON_SIGNALED: return "SINAL";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "SAIU_NORMAL";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USUARIO";
            default: return String.valueOf(reason);
        }
    }

    private static void writeLogcat(@NonNull final Writer w) throws IOException {
        try {
            final Process p = new ProcessBuilder(
                    "logcat", "-d", "-v", "threadtime", "-t", "20000")
                    .redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    w.write(line);
                    w.write('\n');
                }
            }
        } catch (final IOException e) {
            w.write("(não deu para ler o logcat: " + e.getMessage() + ")\n");
        }
    }
}
