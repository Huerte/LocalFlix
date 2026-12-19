"""A small menu for the terminal, so nobody has to remember a command.

Pure standard library. Arrow keys (or j/k) move, Enter chooses, number keys jump, q or Esc goes back.
If the terminal cannot do that (output piped, very old console), it falls back to typing a number.
"""
from __future__ import annotations

import os
import sys

NO_COLOR = bool(os.environ.get("NO_COLOR"))


def _enable_ansi():
    """Windows 10+ consoles understand colour codes once this switch is on."""
    if os.name != "nt":
        return True
    try:
        import ctypes
        k = ctypes.windll.kernel32
        h = k.GetStdHandle(-11)
        mode = ctypes.c_uint32()
        if not k.GetConsoleMode(h, ctypes.byref(mode)):
            return False
        return bool(k.SetConsoleMode(h, mode.value | 0x0004))
    except Exception:
        return False


ANSI = sys.stdout.isatty() and _enable_ansi()


def style(text, code):
    return f"\x1b[{code}m{text}\x1b[0m" if ANSI and not NO_COLOR else text


def bold(t): return style(t, "1")
def dim(t): return style(t, "2")
def green(t): return style(t, "32")
def red(t): return style(t, "31")
def accent(t): return style(t, "33")


def clear():
    if ANSI:
        sys.stdout.write("\x1b[2J\x1b[H")
        sys.stdout.flush()
    else:
        print("\n" * 2)


def interactive():
    return bool(sys.stdin and sys.stdin.isatty() and sys.stdout.isatty())


# --------------------------------------------------------------------------- keys
def read_key():
    """One key press as 'up', 'down', 'enter', 'esc', or the character itself."""
    if os.name == "nt":
        import msvcrt
        ch = msvcrt.getwch()
        if ch in ("\x00", "\xe0"):
            return {"H": "up", "P": "down", "K": "left", "M": "right"}.get(msvcrt.getwch(), "")
        if ch == "\r":
            return "enter"
        if ch == "\x1b":
            return "esc"
        if ch == "\x03":
            raise KeyboardInterrupt
        return ch
    import termios
    import tty
    fd = sys.stdin.fileno()
    old = termios.tcgetattr(fd)
    try:
        tty.setraw(fd)
        ch = sys.stdin.read(1)
        if ch == "\x1b":
            import select
            if select.select([sys.stdin], [], [], 0.05)[0]:
                seq = sys.stdin.read(2)
                return {"[A": "up", "[B": "down", "[C": "right", "[D": "left"}.get(seq, "")
            return "esc"
    finally:
        termios.tcsetattr(fd, termios.TCSADRAIN, old)
    if ch in ("\r", "\n"):
        return "enter"
    if ch == "\x03":
        raise KeyboardInterrupt
    return ch


# --------------------------------------------------------------------------- menus
def menu(title, items, header=(), footer="", start=0):
    """Show a menu and return the index chosen, or None for back/quit.

    items: list of (label, hint). hint is shown dimmed to the right; leave it empty for none.
    header: lines shown under the title (strings, may be styled).
    """
    if not ANSI:
        return _numbered(title, items, header)
    pos = start
    hide = "\x1b[?25l"
    show = "\x1b[?25h"
    sys.stdout.write(hide)
    try:
        while True:
            clear()
            print(f"\n  {bold(title)}\n")
            for line in header:
                print(f"  {line}")
            if header:
                print()
            width = max(len(l) for l, _ in items) + 3
            for i, (label, hint) in enumerate(items):
                n = f"{i + 1}" if i < 9 else " "
                row = f"{label:<{width}}{dim(hint) if hint else ''}"
                if i == pos:
                    print(f"  {accent('>')} {n}  {bold(row)}")
                else:
                    print(f"    {dim(n)}  {row}")
            print(f"\n  {dim(footer or 'Up/Down to move, Enter to choose, q to go back')}")
            sys.stdout.flush()
            k = read_key()
            if k in ("up", "k"):
                pos = (pos - 1) % len(items)
            elif k in ("down", "j"):
                pos = (pos + 1) % len(items)
            elif k == "enter":
                return pos
            elif k in ("esc", "q", "Q"):
                return None
            elif k.isdigit() and 1 <= int(k) <= min(9, len(items)):
                return int(k) - 1
    finally:
        sys.stdout.write(show)
        sys.stdout.flush()


def _numbered(title, items, header):
    print(f"\n  {title}\n")
    for line in header:
        print(f"  {line}")
    if header:
        print()
    for i, (label, hint) in enumerate(items, 1):
        print(f"   {i}. {label}" + (f"   ({hint})" if hint else ""))
    while True:
        try:
            a = input("\n  Type a number (or Enter to go back): ").strip()
        except (EOFError, KeyboardInterrupt):
            return None
        if not a:
            return None
        if a.isdigit() and 1 <= int(a) <= len(items):
            return int(a) - 1
        print("  That is not one of the choices.")


def ask(prompt, default=""):
    """Type a line of text. Empty input returns the default. Returns None if cancelled with Ctrl+C."""
    if ANSI:
        sys.stdout.write("\x1b[?25h")
    try:
        shown = f" [{default}]" if default else ""
        return input(f"  {prompt}{shown}: ").strip().strip('"') or default
    except (EOFError, KeyboardInterrupt):
        print()
        return None


def pause(message="Press Enter to continue"):
    try:
        input(f"\n  {dim(message)}")
    except (EOFError, KeyboardInterrupt):
        pass
