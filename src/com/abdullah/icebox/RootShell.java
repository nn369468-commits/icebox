package com.abdullah.icebox;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs shell commands through root.
 * Once an absolute su path has started a process, every later call uses that exact path.
 * The bare name "su" is only tried while nothing has started yet.
 */
final class RootShell {

    static final class Out {
        final boolean started;
        final int code;
        final String text;
        final String su;

        Out(boolean started, int code, String text, String su) {
            this.started = started;
            this.code = code;
            this.text = text == null ? "" : text;
            this.su = su;
        }

        boolean ok() {
            return started && code == 0;
        }

        boolean timedOut() {
            return started && code == 124;
        }

        String firstLine() {
            String t = text.trim();
            int i = t.indexOf('\n');
            String line = i < 0 ? t : t.substring(0, i);
            return line.length() > 300 ? line.substring(0, 300) : line;
        }
    }

    private static final String[] CANDIDATES = {
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "su"
    };

    private static final long TIMEOUT_MS = 30000L;
    private static final long FIRST_TIMEOUT_MS = 75000L;

    private static String sSu = null;
    private static String sLastError = "";

    private RootShell() {
    }

    static synchronized void setSuPath(String path) {
        if (path != null && path.length() > 0) {
            sSu = path;
        }
    }

    static synchronized String suPath() {
        return sSu;
    }

    static synchronized String lastError() {
        return sLastError;
    }

    /** Runs one shell command as root and returns its output. */
    static synchronized Out run(String command) {
        if (sSu != null) {
            Out o = exec(new String[]{sSu, "-c", command}, TIMEOUT_MS);
            if (o.started) {
                return o;
            }
            sLastError = o.text;
            sSu = null;
        }
        List<String> order = new ArrayList<String>();
        for (int i = 0; i < CANDIDATES.length; i++) {
            order.add(CANDIDATES[i]);
        }
        for (int i = 0; i < order.size(); i++) {
            String su = order.get(i);
            Out o = exec(new String[]{su, "-c", command}, FIRST_TIMEOUT_MS);
            if (o.started) {
                sSu = su;
                return o;
            }
            sLastError = o.text;
        }
        return new Out(false, -1, sLastError, "");
    }

    static Out checkRoot() {
        return run("/system/bin/id 2>/dev/null || id");
    }

    private static Out exec(final String[] argv, long timeoutMs) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    BufferedReader r = null;
                    try {
                        r = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
                        String line;
                        while ((line = r.readLine()) != null) {
                            sb.append(line).append('\n');
                            if (sb.length() > 400000) {
                                break;
                            }
                        }
                    } catch (Exception ignored) {
                        // stream closed
                    } finally {
                        try {
                            if (r != null) {
                                r.close();
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            });
            reader.setDaemon(true);
            reader.start();
            boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!done) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
                return new Out(true, 124, sb.toString() + "\n(انتهت المهلة، يمكن الطلب مستني موافقتك)", argv[0]);
            }
            try {
                reader.join(1500);
            } catch (InterruptedException ignored) {
            }
            return new Out(true, p.exitValue(), sb.toString(), argv[0]);
        } catch (Exception e) {
            return new Out(false, -1, e.getClass().getSimpleName() + ": " + e.getMessage(), argv[0]);
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
