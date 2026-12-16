package com.facturxutils.desktop.worker;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.facturxutils.core.ValidationReport;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

class WorkerResultAdapterTest {
    @Test
    void commandStrategyAppendsOnlyThePrivateJobArgument() {
        WorkerCommandStrategy strategy = new WorkerCommandStrategy(
            List.of("worker-launcher.exe"));
        Path job = Path.of("job-1").toAbsolutePath().normalize();

        assertEquals(
            List.of("worker-launcher.exe", "--job", job.toString()),
            strategy.command(job));
    }

    @Test
    void mapsConvertedXmlNextToTheSourceWithoutReparsingOutput() {
        byte[] xml = "<rsm:CrossIndustryInvoice/>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        WorkerOutput output = new WorkerOutput("invoice.cii.xml", "xml", xml, new ValidationReport());
        WorkerResult result = new WorkerResult(
            "request-1",
            WorkerStatus.SUCCESS,
            new ValidationReport(),
            List.of(output),
            "",
            "");

        Path source = Path.of("source.xml").toAbsolutePath().normalize();
        var mapped = WorkerResultAdapter.ublToCii(result, source);

        assertArrayEquals(xml, mapped.xml());
        assertEquals(source.getParent().resolve("invoice.cii.xml"), mapped.suggestedOutputPath());
    }

    @Test
    void rejectsFailedWorkerResultInsteadOfFallingBackInProcess() {
        WorkerResult failed = WorkerResult.failed("request-2", "UNSUPPORTED", "Operation unavailable.");

        assertThrows(IllegalStateException.class,
            () -> WorkerResultAdapter.validationReport(failed));
        assertThrows(IllegalStateException.class,
            () -> WorkerResultAdapter.singleOutputBytes(failed, "pdf"));
    }
}
