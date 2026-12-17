package com.facturxutils.desktop;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import javafx.stage.Stage;

/**
 * What Windows draws around the main window and JavaFX cannot set: the taskbar icon and the Windows 11 border.
 *
 * <p>JavaFX gives Windows a single 32-pixel icon at every display scale, so at 150% or 200% the taskbar stretches
 * it and the logo blurs. This class hands the window the icon sizes Windows asks for at its current DPI, taken
 * from the PNG frames of {@code peppol-utils.ico}, and again when the window moves to a display with another
 * scale. On Windows 11 it also removes the 1px border the window manager draws around every window, which
 * showed as a grey line with a gap at the rounded corners. Under Windows High Contrast the border stays.
 *
 * <p>Both go through the Foreign Function API on the JavaFX thread, which owns the window: the handle is the
 * thread's active window the first time the main window has focus. Any failure leaves the window as JavaFX
 * drew it. macOS and Linux never reach this class.
 */
final class WindowsWindowFrame {
    static final String ICON_RESOURCE = "peppol-utils.ico";
    private static final int WM_SETICON = 0x0080;
    private static final long ICON_SMALL = 0;
    private static final long ICON_BIG = 1;
    private static final int SM_CXICON = 11;
    private static final int SM_CXSMICON = 49;
    private static final int DWMWA_BORDER_COLOR = 34;
    private static final int DWMWA_COLOR_NONE = 0xFFFFFFFE;
    private static final int DWMWA_COLOR_DEFAULT = 0xFFFFFFFF;
    private static final int ICON_RESOURCE_VERSION = 0x00030000;

    /** One image of an icon file: its edge in pixels and its PNG or DIB bytes. */
    record Frame(int size, byte[] data) {
    }

    private final List<Frame> frames;
    private final MethodHandle getActiveWindow;
    private final MethodHandle getDpiForWindow;
    private final MethodHandle getSystemMetricsForDpi;
    private final MethodHandle createIconFromResourceEx;
    private final MethodHandle sendMessage;
    private final MethodHandle destroyIcon;
    private final MethodHandle dwmSetWindowAttribute;
    private MemorySegment window = MemorySegment.NULL;
    private MemorySegment bigIcon = MemorySegment.NULL;
    private MemorySegment smallIcon = MemorySegment.NULL;
    private int iconDpi;

    private WindowsWindowFrame(List<Frame> frames) {
        this.frames = frames;
        Linker linker = Linker.nativeLinker();
        SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", Arena.global());
        SymbolLookup dwmapi = SymbolLookup.libraryLookup("dwmapi.dll", Arena.global());
        getActiveWindow = linker.downcallHandle(user32.findOrThrow("GetActiveWindow"),
            FunctionDescriptor.of(ADDRESS));
        getDpiForWindow = linker.downcallHandle(user32.findOrThrow("GetDpiForWindow"),
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
        getSystemMetricsForDpi = linker.downcallHandle(user32.findOrThrow("GetSystemMetricsForDpi"),
            FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT));
        createIconFromResourceEx = linker.downcallHandle(user32.findOrThrow("CreateIconFromResourceEx"),
            FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        sendMessage = linker.downcallHandle(user32.findOrThrow("SendMessageW"),
            FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG));
        destroyIcon = linker.downcallHandle(user32.findOrThrow("DestroyIcon"),
            FunctionDescriptor.of(JAVA_INT, ADDRESS));
        dwmSetWindowAttribute = linker.downcallHandle(dwmapi.findOrThrow("DwmSetWindowAttribute"),
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT));
    }

    /** Takes over the taskbar icon and the border of {@code stage} on Windows; elsewhere does nothing. */
    static void install(Stage stage) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            return;
        }
        WindowsWindowFrame frame;
        try (InputStream in = WindowsWindowFrame.class.getResourceAsStream(ICON_RESOURCE)) {
            frame = new WindowsWindowFrame(in == null ? List.of() : frames(in.readAllBytes()));
        } catch (Throwable unavailable) {
            return;
        }
        stage.focusedProperty().addListener((observable, was, focused) -> {
            if (focused) {
                frame.attach();
            }
        });
        stage.outputScaleXProperty().addListener(observable -> frame.refreshIcons());
        HighContrastMode.active().addListener(observable -> frame.refreshBorder());
        if (stage.isFocused()) {
            frame.attach();
        }
    }

    private void attach() {
        if (!window.equals(MemorySegment.NULL)) {
            return;
        }
        try {
            MemorySegment active = (MemorySegment) getActiveWindow.invokeExact();
            if (active.equals(MemorySegment.NULL)) {
                return;
            }
            window = active;
        } catch (Throwable failed) {
            return;
        }
        refreshIcons();
        refreshBorder();
    }

    private void refreshIcons() {
        if (window.equals(MemorySegment.NULL) || frames.isEmpty()) {
            return;
        }
        try {
            int dpi = (int) getDpiForWindow.invokeExact(window);
            if (dpi <= 0 || dpi == iconDpi) {
                return;
            }
            MemorySegment big = icon((int) getSystemMetricsForDpi.invokeExact(SM_CXICON, dpi));
            MemorySegment small = icon((int) getSystemMetricsForDpi.invokeExact(SM_CXSMICON, dpi));
            if (big.equals(MemorySegment.NULL) || small.equals(MemorySegment.NULL)) {
                release(big);
                release(small);
                return;
            }
            long ignored = (long) sendMessage.invokeExact(window, WM_SETICON, ICON_BIG, big.address());
            ignored = (long) sendMessage.invokeExact(window, WM_SETICON, ICON_SMALL, small.address());
            release(bigIcon);
            release(smallIcon);
            bigIcon = big;
            smallIcon = small;
            iconDpi = dpi;
        } catch (Throwable failed) {
            // JavaFX's own icon stays.
        }
    }

    private MemorySegment icon(int size) throws Throwable {
        if (size <= 0) {
            return MemorySegment.NULL;
        }
        byte[] data = frameFor(frames, size).data();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment bytes = arena.allocate(data.length);
            bytes.copyFrom(MemorySegment.ofArray(data));
            return (MemorySegment) createIconFromResourceEx.invokeExact(bytes, data.length, 1,
                ICON_RESOURCE_VERSION, size, size, 0);
        }
    }

    private void release(MemorySegment icon) {
        if (icon.equals(MemorySegment.NULL)) {
            return;
        }
        try {
            int ignored = (int) destroyIcon.invokeExact(icon);
        } catch (Throwable failed) {
            // The handle is freed with the process.
        }
    }

    private void refreshBorder() {
        if (window.equals(MemorySegment.NULL)) {
            return;
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment colour = arena.allocate(JAVA_INT);
            colour.set(JAVA_INT, 0, HighContrastMode.active().get() ? DWMWA_COLOR_DEFAULT : DWMWA_COLOR_NONE);
            int ignored = (int) dwmSetWindowAttribute.invokeExact(window, DWMWA_BORDER_COLOR, colour,
                (int) JAVA_INT.byteSize());
        } catch (Throwable failed) {
            // Windows 10 has no such attribute; its border stays.
        }
    }

    /** The images of an icon file, smallest first. */
    static List<Frame> frames(byte[] ico) {
        ByteBuffer buffer = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN);
        if (ico.length < 6 || buffer.getShort(0) != 0 || buffer.getShort(2) != 1) {
            return List.of();
        }
        int count = Short.toUnsignedInt(buffer.getShort(4));
        List<Frame> frames = new ArrayList<>();
        for (int i = 0; i < count && 6 + 16 * (i + 1) <= ico.length; i++) {
            int entry = 6 + 16 * i;
            int edge = Byte.toUnsignedInt(ico[entry]);
            long length = Integer.toUnsignedLong(buffer.getInt(entry + 8));
            long offset = Integer.toUnsignedLong(buffer.getInt(entry + 12));
            if (offset + length <= ico.length) {
                byte[] data = new byte[(int) length];
                System.arraycopy(ico, (int) offset, data, 0, (int) length);
                frames.add(new Frame(edge == 0 ? 256 : edge, data));
            }
        }
        frames.sort(Comparator.comparingInt(Frame::size));
        return List.copyOf(frames);
    }

    /** The smallest image at least {@code size} pixels wide, so Windows only ever scales down. */
    static Frame frameFor(List<Frame> frames, int size) {
        for (Frame frame : frames) {
            if (frame.size() >= size) {
                return frame;
            }
        }
        return frames.getLast();
    }
}
