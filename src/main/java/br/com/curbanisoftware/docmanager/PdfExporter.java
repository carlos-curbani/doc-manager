package br.com.curbanisoftware.docmanager;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;

final class PdfExporter {
    private static final byte[] PDF_HEADER = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    static final int BATCH_SIZE = 16;

    static Path executable() throws IOException {
        String appDirectory = System.getProperty("docmanager.appdir");
        Path office = null;
        if (appDirectory != null) {
            office = Path.of(appDirectory).resolveSibling("libreoffice");
        } else {
            String configured = System.getenv("DOC_MANAGER_LIBREOFFICE");
            String programFiles = System.getenv("ProgramFiles");
            if (configured != null && !configured.isBlank()) {
                office = Path.of(configured);
            } else if (programFiles != null) {
                office = Path.of(programFiles, "LibreOffice");
            }
        }
        if (office != null) {
            Path executable = office.resolve("program/soffice.exe");
            if (Files.isRegularFile(executable)) {
                return executable;
            }
        }
        throw new IOException("O conversor PDF não foi encontrado. Extraia todo o ZIP do Doc Manager "
                + "e mantenha a pasta libreoffice junto ao executável.");
    }

    static void convert(Path executable, Path work, Collection<Path> documents) throws IOException {
        var command = new ArrayList<>(List.of(executable.toAbsolutePath().toString(),
                "-env:UserInstallation=" + work.resolve("perfil").toUri().toASCIIString(),
                "--headless", "--nologo", "--norestore", "--convert-to", "pdf:writer_pdf_Export",
                "--outdir", work.toAbsolutePath().toString()));
        for (Path document : documents) {
            command.add(document.getFileName().toString());
        }
        var builder = new ProcessBuilder(command).directory(work.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        String appDirectory = System.getProperty("docmanager.appdir");
        if (appDirectory != null) {
            Path runtime = Path.of(appDirectory).resolveSibling("runtime").resolve("bin");
            var environment = builder.environment();
            String pathVariable = environment.keySet().stream().filter("Path"::equalsIgnoreCase)
                    .findFirst().orElse("Path");
            environment.compute(pathVariable, (key, value) -> runtime + ";" + (value == null ? "" : value));
        }
        Process process = builder.start();
        try {
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                stop(process);
                throw new IOException("O conversor PDF excedeu o tempo de processamento.");
            }
            if (process.exitValue() != 0) {
                throw new IOException("O conversor PDF foi encerrado com o código " + process.exitValue() + ".");
            }
        } catch (InterruptedException error) {
            stop(process);
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("A conversão para PDF foi interrompida.");
        }
    }

    static Path result(Path document) throws IOException {
        String name = document.getFileName().toString();
        Path pdf = document.resolveSibling(name.substring(0, name.lastIndexOf('.')) + ".pdf");
        if (Files.isRegularFile(pdf)) {
            try (var stream = Files.newInputStream(pdf)) {
                if (Arrays.equals(stream.readNBytes(PDF_HEADER.length), PDF_HEADER)) {
                    return pdf;
                }
            }
        }
        throw new IOException("Não foi possível converter o documento para PDF.");
    }

    private static void stop(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }
}
