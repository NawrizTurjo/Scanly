#!/usr/bin/env python3
"""Emulator smoke suite: drives an installed debug build through the flows that broke most often.

    python scripts/e2e/smoke.py [--apk app/build/outputs/apk/debug/app-debug.apk] [scenario ...]

Needs one running emulator (or device) on adb and no other test traffic. It uses only the standard library:
uiautomator dumps for finding elements, `input` for gestures. Each scenario prints PASS or FAIL with the reason
and the run ends with a summary; the exit code is the number of failures. Screenshots of failures land in
work/e2e-failures/ (git-ignored).
"""
import argparse
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
ADB = os.environ.get("ADB") or os.path.join(
    os.environ.get("ANDROID_HOME", "G:/Android/Sdk"), "platform-tools", "adb.exe" if os.name == "nt" else "adb")
PACKAGE = "dev.turjo.paperless"
FIXTURES = os.path.join(ROOT, "test-data", "pdf")
PICKER_DIR = "/sdcard/Download/pdftest"
ENV = dict(os.environ, MSYS_NO_PATHCONV="1")


def adb(*args, check=True, capture=True):
    result = subprocess.run([ADB, *args], env=ENV, capture_output=capture, text=True, encoding="utf-8")
    if check and result.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout if capture else ""


class Screen:
    """One uiautomator dump, searched by visible text or content description."""

    def __init__(self):
        for _ in range(3):
            adb("shell", "uiautomator", "dump", "/sdcard/e2e.xml", check=False)
            xml = adb("exec-out", "cat", "/sdcard/e2e.xml", check=False)
            if xml.strip().startswith("<"):
                break
            time.sleep(0.5)
        self.nodes = []
        if xml.strip().startswith("<"):
            for node in ET.fromstring(xml).iter("node"):
                text, desc = node.get("text", ""), node.get("content-desc", "")
                if not (text or desc):
                    continue
                left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "0,0,0,0")))
                self.nodes.append((text, desc, (left + right) // 2, (top + bottom) // 2))

    def find(self, label, index=0, exact=True):
        hits = [n for n in self.nodes if (n[0] == label or n[1] == label)] if exact else []
        if not hits:
            hits = [n for n in self.nodes if label.lower() in (n[0] + " " + n[1]).lower()]
        return hits[index] if len(hits) > index else None

    def has(self, label, exact=True):
        return self.find(label, exact=exact) is not None


class Failure(Exception):
    pass


def wait_for(label, timeout=12, exact=True):
    end = time.time() + timeout
    while time.time() < end:
        screen = Screen()
        if screen.has(label, exact):
            return screen
        time.sleep(0.8)
    raise Failure(f"'{label}' never appeared")


def tap(label, index=0, timeout=12, exact=True):
    screen = wait_for(label, timeout, exact)
    node = screen.find(label, index, exact)
    adb("shell", "input", "tap", str(node[2]), str(node[3]))
    time.sleep(0.8)


def back(times=1):
    for _ in range(times):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(0.8)


def expect(label, timeout=8, exact=True):
    wait_for(label, timeout, exact)


def expect_absent(label, timeout=3, exact=True):
    time.sleep(timeout)
    if Screen().has(label, exact):
        raise Failure(f"'{label}' should not be on screen")


def launch(fresh=False):
    if fresh:
        adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(3)


def dismiss_intro():
    """First launch can show a what's-new card or tour; close whatever offers to."""
    for _ in range(4):
        screen = Screen()
        if screen.has("Shortcuts"):
            return
        for label in ("Got it", "Skip", "Done", "Close", "Not now", "Continue"):
            if screen.has(label):
                tap(label)
                break
        else:
            return


def go_home():
    for _ in range(4):
        if Screen().has("Shortcuts"):
            return
        back()
    launch()
    expect("Shortcuts")


def pick_file(name):
    """In the system picker: open the fixtures folder if needed and choose a file."""
    end = time.time() + 15
    while time.time() < end:
        screen = Screen()
        if screen.has(name):
            tap(name)
            return
        if screen.has("pdftest"):
            tap("pdftest")
        time.sleep(0.8)
    raise Failure(f"picker never showed {name}")


# ---------------------------------------------------------------- scenarios

def back_leaves_in_order():
    go_home()
    tap("Settings")
    expect("Appearance")
    back()
    expect("Shortcuts")
    back()
    # Leaving the app takes a moment on a cold install; give it a few seconds before judging.
    end = time.time() + 6
    while time.time() < end:
        if not Screen().has("Shortcuts"):
            break
        time.sleep(0.8)
    else:
        raise Failure("Back on Home did not leave the app")
    launch()


def tools_open_the_picker():
    go_home()
    tap("Compress")
    # The picker (system documents UI) must be up without any intermediate page.
    end = time.time() + 10
    while time.time() < end:
        screen = Screen()
        if screen.has("Show roots") or screen.has("Downloads"):
            break
        time.sleep(0.8)
    else:
        raise Failure("the file picker did not open from the tool")
    # Backing out of the picker (it may first go up one folder) lands where the tool was started: Home.
    for _ in range(4):
        back()
        if Screen().has("Shortcuts"):
            return
    raise Failure("backing out of the picker did not return to Home")


def files_cards_have_a_visible_menu():
    go_home()
    tap("Files")
    time.sleep(1.5)
    screen = Screen()
    if not (screen.has("More options") or screen.has("No documents", exact=False)):
        raise Failure("Files cards show no visible menu button")
    go_home()


def reader_annotation_bar_shows_sign():
    go_home()
    tap("Reader")
    tap("Open PDF", timeout=10)
    pick_file("multipage-15.pdf")
    expect("Annotate", timeout=15)
    tap("Annotate")
    for label in ("Sign", "Pen", "Highlight", "Undo", "Done"):
        expect(label)
    tap("Sign")
    # No saved signature yet: the drawing pad opens directly. A saved one shows the picker.
    end = time.time() + 6
    while time.time() < end:
        screen = Screen()
        if screen.has("Draw your signature here") or screen.has("New signature…"):
            break
        time.sleep(0.6)
    else:
        raise Failure("Sign did not open the pad or the picker")
    tap("Cancel")
    tap("Done")
    time.sleep(1)
    if Screen().has("Discard"):
        tap("Discard")


def reader_menu_has_sign():
    go_home()
    tap("Reader")
    expect("Reader options", timeout=10)
    tap("Reader options")
    expect("Sign this PDF")
    back()


def tap_last(label):
    """The dialog's own button is the last match; the screen behind it can carry the same label."""
    screen = wait_for(label)
    hits = [n for n in screen.nodes if n[0] == label or n[1] == label]
    adb("shell", "input", "tap", str(hits[-1][2]), str(hits[-1][3]))
    time.sleep(0.8)


def password_pdf_unlocks():
    go_home()
    tap("Reader")
    tap("Open PDF", timeout=10)
    pick_file("encrypted-aes256.pdf")
    expect("Unlock", timeout=12)
    tap("Unlock")
    expect("Password", exact=False)
    tap("Password", exact=False)
    adb("shell", "input", "text", "wrong")
    time.sleep(1.2)
    # The first tap can land while the dialog is still settling; one retry is enough.
    for attempt in range(2):
        tap_last("Unlock")
        try:
            expect("Wrong password", exact=False, timeout=6)
            return
        except Failure:
            if attempt == 1:
                raise


SCENARIOS = {
    "back": back_leaves_in_order,
    "tools_picker": tools_open_the_picker,
    "files_menu": files_cards_have_a_visible_menu,
    "annotate_sign": reader_annotation_bar_shows_sign,
    "reader_menu_sign": reader_menu_has_sign,
    "password": password_pdf_unlocks,
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", help="install this APK first")
    parser.add_argument("scenarios", nargs="*")
    args = parser.parse_args()
    if "device" not in adb("devices"):
        sys.exit("no emulator or device on adb")
    if args.apk:
        adb("install", "-r", args.apk)
    adb("shell", "mkdir", "-p", PICKER_DIR)
    # Pushing over an existing file leaves the picker's media index stale, so only push what is missing.
    present = set(adb("shell", "ls", PICKER_DIR, check=False).split())
    for name in os.listdir(FIXTURES):
        if name.endswith(".pdf") and name not in present:
            adb("push", os.path.join(FIXTURES, name), f"{PICKER_DIR}/{name}")
    chosen = args.scenarios or list(SCENARIOS)
    # Start from a clean install state so earlier tabs and grants cannot colour the result.
    adb("shell", "pm", "clear", PACKAGE)
    launch(fresh=True)
    dismiss_intro()
    failures = 0
    for name in chosen:
        try:
            SCENARIOS[name]()
            print(f"PASS  {name}")
        except Exception as error:  # a failing scenario must not stop the rest
            failures += 1
            print(f"FAIL  {name}: {error}")
            out = os.path.join(ROOT, "work", "e2e-failures")
            os.makedirs(out, exist_ok=True)
            with open(os.path.join(out, f"{name}.png"), "wb") as handle:
                handle.write(subprocess.run([ADB, "exec-out", "screencap", "-p"], env=ENV, capture_output=True).stdout)
            launch(fresh=True)
    print(f"{len(chosen) - failures} passed, {failures} failed")
    sys.exit(failures)


if __name__ == "__main__":
    main()
