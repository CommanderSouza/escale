package com.nutomic.syncthingandroid.util;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import com.google.common.base.Charsets;
import com.nutomic.syncthingandroid.R;
import com.nutomic.syncthingandroid.service.Constants;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Escale: the parts of Syncthing-Fork's Util that the service and the screens need.
 */
public class Util {

    private static final String TAG = "SyncthingNativeCode";

    private static final long KILL_TIMEOUT_MS = 20_000;

    private static final Pattern CONFLICT_FILE =
            Pattern.compile(".*\\.sync-conflict-\\d{8}-\\d{6}-[a-zA-Z0-9]{7}.*", Pattern.DOTALL);

    private Util() {
    }

    /**
     * Converts a number of bytes to a human readable file size (eg 3.5 GiB).
     * <p>
     * Based on http://stackoverflow.com/a/5599842
     */
    public static String readableFileSize(Context context, double bytes) {
        final String[] units = context.getResources().getStringArray(R.array.syncthing_file_size_units);
        if (bytes <= 0) return "0 " + units[0];
        int digitGroups = (int) (Math.log10(bytes) / Math.log10(1024));
        return new DecimalFormat("#,##0.#")
                .format(bytes / Math.pow(1024, digitGroups)) + " " + units[digitGroups];
    }

    /**
     * Converts a number of bytes to a human readable transfer rate in bytes per second
     * (eg 100 KiB/s).
     * <p>
     * Based on http://stackoverflow.com/a/5599842
     */
    public static String readableTransferRate(Context context, long bits) {
        final String[] units = context.getResources().getStringArray(R.array.syncthing_transfer_rate_units);
        long bytes = bits / 8;
        if (bytes <= 0) return "0 " + units[0];
        int digitGroups = (int) (Math.log10(bytes) / Math.log10(1024));
        return new DecimalFormat("#,##0.#")
                .format(bytes / Math.pow(1024, digitGroups)) + " " + units[digitGroups];
    }

    /**
     * Look for running processes and return an array
     * containing the PIDs of found instances.
     */
    public static List<String> getProcessPIDs(final String processName) {
        List<String> processPIDs = new ArrayList<String>();
        String output = runShellCommandGetOutput("ps\n");
        if (TextUtils.isEmpty(output)) {
            Log.w(TAG, "getProcessPIDs: Failed to list processes. ps command returned empty.");
            return processPIDs;
        }

        String lines[] = output.split("\n");
        if (lines.length == 0) {
            Log.w(TAG, "getProcessPIDs: Failed to list processes. ps command returned no rows.");
            return processPIDs;
        }

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.contains(processName)) {
                String processPID = line.trim().split("\\s+")[1];
                // Log.v(TAG, "getProcessPIDs: Found PID [" + processPID + "] for ["+ processName + "]");
                processPIDs.add(processPID);
            }
        }
        return processPIDs;
    }

    /**
     * Look for running processes and end them gracefully.
     */
    public static void killProcess(final String processName) {
        int exitCode;
        List<String> processPIDs = getProcessPIDs(processName);
        if (processPIDs.isEmpty()) {
            Log.v(TAG, "killProcess: Found no running instances of [" + processName + "]");
            return;
        }
        for (String processPID : processPIDs) {
            exitCode = runShellCommand("kill -SIGINT " + processPID + "\n");
            if (exitCode != 0) {
                Log.w(TAG, "killProcess: Failed to send kill SIGINT to process [" + processPID +
                        "] exit code " + Integer.toString(exitCode));
            }
        }

        /**
         * Wait for process to end.
         */
        final long deadline = SystemClock.elapsedRealtime() + KILL_TIMEOUT_MS;
        boolean forced = false;
        while (!(processPIDs = getProcessPIDs(processName)).isEmpty()) {
            if (!forced && SystemClock.elapsedRealtime() > deadline) {
                // Escale: never wait forever.
                forced = true;
                for (String processPID : processPIDs) {
                    Log.w(TAG, "killProcess: Forcing process [" + processPID + "] to end");
                    runShellCommand("kill -9 " + processPID + "\n");
                }
            } else if (SystemClock.elapsedRealtime() > deadline + KILL_TIMEOUT_MS) {
                Log.e(TAG, "killProcess: Gave up on [" + processName + "]");
                return;
            }
            SystemClock.sleep(150);
        }
        Log.d(TAG, "killProcess: No more instances of [" + processName + "] running");
    }

    /**
     * Run command in a shell and return the exit code.
     */
    public static int runShellCommand(String cmd) {
        // Assume "failure" exit code if an error is caught.
        // Note: redirectErrorStream(true); System.getProperty("line.separator");
        int exitCode = 255;
        Process shellProc = null;
        DataOutputStream shellOut = null;
        try {
            shellProc = Runtime.getRuntime().exec("sh");
            shellOut = new DataOutputStream(shellProc.getOutputStream());
            BufferedWriter bufferedWriter = new BufferedWriter(new OutputStreamWriter(shellOut));
            Log.d(TAG, "runShellCommand: " + cmd);
            bufferedWriter.write(cmd);
            bufferedWriter.flush();
            shellOut.close();
            shellOut = null;
            BufferedReader bufferedReader = null;
            try {
                bufferedReader = new BufferedReader(new InputStreamReader(shellProc.getInputStream(), Charsets.UTF_8));
                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    Log.v(TAG, "runShellCommand: " + line);
                }
            } catch (IOException e) {
                Log.w(TAG, "runShellCommand: Failed to read output", e);
            } finally {
                if (bufferedReader != null) {
                    bufferedReader.close();
                }
            }
            exitCode = shellProc.waitFor();
        } catch (IOException | InterruptedException e) {
            Log.w(TAG, "runShellCommand: Exception", e);
        } finally {
            try {
                if (shellOut != null) {
                    shellOut.close();
                }
            } catch (IOException e) {
                Log.w(TAG, "runShellCommand: Failed to close stream", e);
            }
            if (shellProc != null) {
                shellProc.destroy();
            }
        }
        return exitCode;
    }

    public static String runShellCommandGetOutput(String cmd) {
        // Note: redirectErrorStream(true); System.getProperty("line.separator");
        int exitCode = 255;
        String capturedStdOut = "";
        Process shellProc = null;
        DataOutputStream shellOut = null;
        try {
            shellProc = Runtime.getRuntime().exec("sh");
            shellOut = new DataOutputStream(shellProc.getOutputStream());
            BufferedWriter bufferedWriter = new BufferedWriter(new OutputStreamWriter(shellOut));
            Log.d(TAG, "runShellCommandGetOutput: " + cmd);
            bufferedWriter.write(cmd);
            bufferedWriter.flush();
            shellOut.close();
            shellOut = null;
            BufferedReader bufferedReader = null;
            try {
                bufferedReader = new BufferedReader(new InputStreamReader(shellProc.getInputStream(), Charsets.UTF_8));
                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    // Log.i(TAG, "runShellCommandGetOutput: " + line);
                    capturedStdOut = capturedStdOut + line + "\n";
                }
            } catch (IOException e) {
                Log.w(TAG, "runShellCommandGetOutput: Failed to read output", e);
            } finally {
                if (bufferedReader != null) {
                    bufferedReader.close();
                }
            }
            exitCode = shellProc.waitFor();
            if (exitCode != 0) {
                Log.i(TAG, "runShellCommandGetOutput: Exited with code " + exitCode);
            }
        } catch (IOException | InterruptedException e) {
            Log.w(TAG, "runShellCommandGetOutput: Exception", e);
        } finally {
            try {
                if (shellOut != null) {
                    shellOut.close();
                }
            } catch (IOException e) {
                Log.w(TAG, "runShellCommandGetOutput: Failed to close shell stream", e);
            }
            if (shellProc != null) {
                shellProc.destroy();
            }
        }

        // Return captured command line output.
        return capturedStdOut;
    }

    /**
     * Check if a TCP is listening on the local device on a specific port.
     */
    public static Boolean isTcpPortListening(Integer port) {
        // Escale: apps cannot read the list of ports on Android 10 and later, so try to connect.
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 500);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Converts dateTime to readable localized string.
     */
    public static String formatDateTime(String dateTime) {
        // Convert dateTime to readable localized string.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return dateTime;
        }

        ZonedDateTime parsedDateTime = ZonedDateTime.parse(dateTime);
        ZonedDateTime zonedDateTime = parsedDateTime.withZoneSameInstant(ZoneId.systemDefault());
        DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.getDefault());
        return formatter.format(zonedDateTime);
    }

    public static String formatTime(String dateTime) {
        // Convert dateTime to readable localized string.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return dateTime;
        }

        ZonedDateTime parsedDateTime = ZonedDateTime.parse(dateTime);
        ZonedDateTime zonedDateTime = parsedDateTime.withZoneSameInstant(ZoneId.systemDefault());
        DateTimeFormatter formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withLocale(Locale.getDefault());
        return formatter.format(zonedDateTime);
    }

    /**
     * Converts local time to ZonedDateTime.
     */
    public static String getLocalZonedDateTime() {
        // Example: "2021-02-11T22:11:29.356Z"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return "2021-02-11T22:11:29.356Z";
        }
        return ZonedDateTime.ofLocal(LocalDateTime.now(), ZoneId.of("UTC"), ZoneOffset.UTC)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * Returns the conflict files below absPath, relative to it. Versions are left out.
     * Escale: walks the folder itself instead of running "find" in a shell, and never follows links.
     */
    public static String[] getSyncConflictFiles(final String absPath) {
        final List<String> result = new ArrayList<>();
        final ArrayDeque<String> pending = new ArrayDeque<>();
        pending.push("");
        while (!pending.isEmpty() && !Thread.currentThread().isInterrupted()) {
            final String dir = pending.pop();
            final File[] children = new File(absPath, dir).listFiles();
            if (children == null) {
                continue;
            }
            for (File child : children) {
                final String relative = dir + child.getName();
                if (child.isDirectory()) {
                    if (!relative.equals(Constants.FOLDER_NAME_STVERSIONS)
                            && !java.nio.file.Files.isSymbolicLink(child.toPath())) {
                        pending.push(relative + "/");
                    }
                } else if (CONFLICT_FILE.matcher(child.getName()).matches()) {
                    result.add(relative);
                }
            }
        }
        return result.toArray(new String[0]);
    }
}
