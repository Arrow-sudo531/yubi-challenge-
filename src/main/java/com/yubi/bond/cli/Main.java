package com.yubi.bond.cli;

import java.io.PrintStream;
import java.util.List;

/**
 * Command-line entry point.
 *
 * <p>Skeleton stage: only {@code version} exists. Later steps add {@code price}, {@code curve},
 * {@code elasticity} and {@code bench}. Exit codes: 0 success, 2 usage error.
 */
public final class Main {

    public static final String ENGINE_NAME = "yubi-bond-engine";
    public static final String ENGINE_VERSION = "1.0.0";

    private Main() {
    }

    public static void main(String[] args) {
        int code = run(List.of(args), System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    /** Testable entry point: no System.exit, explicit streams. */
    static int run(List<String> args, PrintStream out, PrintStream err) {
        String command = args.isEmpty() ? "version" : args.get(0);
        switch (command) {
            case "version" -> {
                out.println("{\"engine\":\"" + ENGINE_NAME + "\",\"version\":\"" + ENGINE_VERSION + "\"}");
                return 0;
            }
            default -> {
                err.println("Unknown command: " + command);
                err.println("Usage: bond-engine version");
                return 2;
            }
        }
    }
}
