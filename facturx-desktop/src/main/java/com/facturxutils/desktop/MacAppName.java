package com.facturxutils.desktop;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * The app's name in the macOS menu bar and Dock when the JAR runs on a plain Java runtime.
 *
 * <p>macOS takes the name from the bundle of the running program, which is {@code java}. JavaFX does not read
 * {@code -Xdock:name}, so the name is put in this process's copy of the bundle information before JavaFX starts
 * and given to Launch Services once the window shows. Nothing on disk changes, and a macOS that refuses leaves the
 * name as it was. Only {@link FacturxDesktopLauncher} uses this class: the Windows executable never reaches it.
 */
final class MacAppName {
    private static final String FRAMEWORKS = "/System/Library/Frameworks/";
    private static final String CORE_FOUNDATION = FRAMEWORKS + "CoreFoundation.framework/CoreFoundation";
    private static final String LAUNCH_SERVICES =
        FRAMEWORKS + "CoreServices.framework/Frameworks/LaunchServices.framework/LaunchServices";
    private static final int UTF_8 = 0x08000100;
    private static final int CURRENT_SESSION = -2;

    private MacAppName() {
    }

    /** Before JavaFX starts: the bold name in the menu bar, and the "Hide" and "Quit" items JavaFX names after it. */
    static void beforeStart(String name) {
        try {
            SymbolLookup foundation = SymbolLookup.libraryLookup(CORE_FOUNDATION, Arena.global());
            MemorySegment bundle = (MemorySegment) function(foundation, "CFBundleGetMainBundle", ADDRESS).invokeExact();
            if (isNull(bundle)) {
                return;
            }
            MemorySegment information = (MemorySegment) function(foundation, "CFBundleGetInfoDictionary", ADDRESS,
                ADDRESS).invokeExact(bundle);
            if (isNull(information)) {
                return;
            }
            MethodHandle set = Linker.nativeLinker().downcallHandle(foundation.findOrThrow("CFDictionarySetValue"),
                FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS));
            MemorySegment value = string(foundation, name);
            set.invokeExact(information, string(foundation, "CFBundleName"), value);
            set.invokeExact(information, string(foundation, "CFBundleDisplayName"), value);
        } catch (Throwable refused) {
            // The app works the same under the name "java".
        }
    }

    /** Once the window shows: the name under the Dock icon and in the app switcher. */
    static void whenShown(String name) {
        try {
            SymbolLookup foundation = SymbolLookup.libraryLookup(CORE_FOUNDATION, Arena.global());
            SymbolLookup services = SymbolLookup.libraryLookup(LAUNCH_SERVICES, Arena.global());
            MemorySegment application =
                (MemorySegment) function(services, "_LSGetCurrentApplicationASN", ADDRESS).invokeExact();
            if (isNull(application)) {
                return;
            }
            MemorySegment key = services.findOrThrow("_kLSDisplayNameKey").reinterpret(ADDRESS.byteSize())
                .get(ADDRESS, 0);
            int status = (int) function(services, "_LSSetApplicationInformationItem", JAVA_INT,
                JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS)
                .invokeExact(CURRENT_SESSION, application, key, string(foundation, name), MemorySegment.NULL);
        } catch (Throwable refused) {
            // The app works the same under the name "java".
        }
    }

    private static MethodHandle function(SymbolLookup library, String name, MemoryLayout result,
        MemoryLayout... arguments) {
        return Linker.nativeLinker().downcallHandle(library.findOrThrow(name),
            FunctionDescriptor.of(result, arguments));
    }

    /** A CFString that lives as long as the process. */
    private static MemorySegment string(SymbolLookup foundation, String text) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            return (MemorySegment) function(foundation, "CFStringCreateWithCString", ADDRESS, ADDRESS, ADDRESS, JAVA_INT)
                .invokeExact(MemorySegment.NULL, arena.allocateFrom(text), UTF_8);
        }
    }

    private static boolean isNull(MemorySegment address) {
        return address.address() == 0;
    }
}
