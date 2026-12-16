package com.facturxutils.core;

import com.facturxutils.core.internal.VesRegistries;
import java.time.LocalDate;
import java.util.List;

/** Runs a check on the last day of the ZUGFeRD 2.5.2 / Factur-X 1.07 rules and on the first day of 2.6 / 1.10. */
final class ReferenceDays {
    static final LocalDate LAST_DAY_OF_2_5 = LocalDate.of(2027, 1, 3);
    static final LocalDate FIRST_DAY_OF_2_6 = LocalDate.of(2027, 1, 4);
    static final List<LocalDate> BOTH = List.of(LAST_DAY_OF_2_5, FIRST_DAY_OF_2_6);

    interface Check {
        void run() throws Exception;
    }

    private ReferenceDays() {
    }

    static void on(LocalDate day, Check check) throws Exception {
        String before = System.getProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
        System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, day.toString());
        try {
            check.run();
        } finally {
            if (before == null) {
                System.clearProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
            } else {
                System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, before);
            }
        }
    }

    /**
     * The findings that are more than information: those of {@code report}, and those of the hybrid
     * container rules without the German relaxation, as a PDF this application makes must pass them.
     */
    static List<String> problems(ValidationReport report, java.nio.file.Path pdf) throws Exception {
        List<String> problems = new java.util.ArrayList<>();
        List<ValidationIssue> issues = new java.util.ArrayList<>(report.issues());
        if (pdf != null) {
            issues.addAll(KaltblutHybridSupport.validate(pdf, false).issues());
        }
        for (ValidationIssue issue : issues) {
            if (issue.blocking() || issue.fatal() || issue.severity() != Severity.INFO) {
                problems.add(issue.severity() + " " + issue.layer() + " " + issue.code() + " " + issue.message());
            }
        }
        return problems;
    }
}
