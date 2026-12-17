package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class WindowsWindowFrameTest {
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G'};

    @Test
    void readsEveryTaskbarSizeAsPngFromTheBundledIcon() throws IOException {
        List<WindowsWindowFrame.Frame> frames = bundledFrames();

        assertEquals(List.of(16, 20, 24, 32, 40, 48, 64, 128, 256),
            frames.stream().map(WindowsWindowFrame.Frame::size).toList());
        for (WindowsWindowFrame.Frame frame : frames) {
            byte[] head = java.util.Arrays.copyOf(frame.data(), 4);
            assertArrayEquals(PNG_SIGNATURE, head, "frame " + frame.size());
        }
    }

    @Test
    void picksTheExactSizeOrTheNextLargerOne() throws IOException {
        List<WindowsWindowFrame.Frame> frames = bundledFrames();

        assertEquals(64, WindowsWindowFrame.frameFor(frames, 64).size());
        assertEquals(48, WindowsWindowFrame.frameFor(frames, 48).size());
        assertEquals(64, WindowsWindowFrame.frameFor(frames, 56).size());
        assertEquals(32, WindowsWindowFrame.frameFor(frames, 28).size());
        assertEquals(256, WindowsWindowFrame.frameFor(frames, 320).size());
    }

    @Test
    void ignoresDataThatIsNotAnIconFile() {
        assertTrue(WindowsWindowFrame.frames(new byte[] {1, 2, 3}).isEmpty());
        assertTrue(WindowsWindowFrame.frames("<svg/>".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).isEmpty());
    }

    private static List<WindowsWindowFrame.Frame> bundledFrames() throws IOException {
        try (InputStream in = WindowsWindowFrame.class.getResourceAsStream(WindowsWindowFrame.ICON_RESOURCE)) {
            assertNotNull(in);
            return WindowsWindowFrame.frames(in.readAllBytes());
        }
    }
}
