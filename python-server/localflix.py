#!/usr/bin/env python3
"""
LocalFlix - your own movie library, on every screen in the house.

    py localflix.py                 open the menu
    py localflix.py start           start the server now
    py localflix.py --movies D:\\Films    start with another folder (not saved)
    py localflix.py --help          every option
"""
from __future__ import annotations

import argparse
import logging
import os
import subprocess
import sys
import threading
import webbrowser

# Make sure the console can print on every Windows code page.
for _s in (sys.stdout, sys.stderr):
    try:
        _s.reconfigure(errors="replace")
    except Exception:
        pass

from lf import tui  # noqa: E402
from lf.core import VERSION, cfg  # noqa: E402


def parse_args():
    p = argparse.ArgumentParser(
        prog="localflix",
        description="Stream your local movies to any device on your network. Run with no options to open the menu.",
        epilog="Settings made in the menu are saved in config.json. Options below apply to this run only.",
    )
    p.add_argument("command", nargs="?", choices=["start", "menu", "firewall"], help="start: run the server  |  menu: open the menu  |  firewall: allow connections (Windows)")
    p.add_argument("--movies", metavar="FOLDER", help="folder that contains your movies")
    p.add_argument("--subtitles", metavar="FOLDER", help="folder that contains subtitle files")
    p.add_argument("--port", type=int, help="port to listen on (default 8080)")
    p.add_argument("--tmdb-key", metavar="KEY", help="free TMDB key: more poster choices, plus genres and descriptions (this run only)")
    p.add_argument("--no-browser", action="store_true", help="do not open the browser")
    p.add_argument("--local-only", action="store_true", help="only accept connections from this computer")
    p.add_argument("--remote-admin", action="store_true", help="let other devices change folder settings")
    p.add_argument("--firewall", action="store_true", help=argparse.SUPPRESS)   # old spelling of: firewall
    return p.parse_args()


# --------------------------------------------------------------------------- small jobs
def open_firewall(port):
    """Windows only. Returns True when both rules were added."""
    if os.name != "nt":
        return True
    ok = True
    for name, proto, p in ((f"LocalFlix {port}", "TCP", port), ("LocalFlix discovery", "UDP", 50505)):
        res = subprocess.run(["netsh", "advfirewall", "firewall", "add", "rule", f"name={name}", "dir=in", "action=allow",
                              f"protocol={proto}", f"localport={p}", "profile=any"], capture_output=True, text=True)
        ok = ok and res.returncode == 0
    return ok


def firewall_command():
    ok = open_firewall(cfg.port)
    if os.name != "nt":
        print("  The firewall step is only needed on Windows.")
    elif ok:
        print("  Done. Phones and TVs on your Wi-Fi can now connect.")
    else:
        print("  This needs administrator rights.")
        print("  Open a terminal with 'Run as administrator' and run:   py localflix.py firewall")
    return ok


def check_folder(path):
    path = os.path.expanduser(path)
    if os.path.isdir(path):
        return path
    print(f"  Cannot find that folder: {path}")
    return None


def set_movie_folder(path):
    cfg.set("movies_dir", path)
    guess = os.path.join(path, "subtitle")
    cfg.set("subtitle_dir", guess if os.path.isdir(guess) else "")


# --------------------------------------------------------------------------- the menu
def short(path, n=46):
    return path if len(path) <= n else "..." + path[-(n - 3):]


def flip(key):
    cfg.set(key, not cfg.get(key))


def settings_menu():
    pos = 0
    while True:
        items = [
            ("Subtitle folder", short(cfg.get("subtitle_dir")) if cfg.get("subtitle_dir") else "automatic"),
            ("Port", str(cfg.port)),
            ("Open the browser when it starts", "on" if cfg.get("open_browser") else "off"),
            ("Let other devices change folders", "on" if cfg.get("remote_admin") else "off"),
            ("TMDB key (more posters, genres, descriptions)", "set" if cfg.get("tmdb_key") else "not set"),
        ]
        if os.name == "nt":
            items.append(("Allow phones and TVs through the firewall", "run once"))
        i = tui.menu("Settings", items, footer="Enter to change, q to go back", start=pos)
        if i is None:
            return
        pos = i
        if i == 0:
            v = tui.ask("Subtitle folder (empty = automatic)", cfg.get("subtitle_dir"))
            if v is not None:
                if not v or os.path.isdir(os.path.expanduser(v)):
                    cfg.set("subtitle_dir", os.path.expanduser(v))
                else:
                    print(f"  Cannot find that folder: {v}")
                    tui.pause()
        elif i == 1:
            v = tui.ask("Port", str(cfg.port))
            if v is not None:
                if v.isdigit() and 1024 <= int(v) <= 65535:
                    cfg.set("port", int(v))
                else:
                    print("  Use a number from 1024 to 65535.")
                    tui.pause()
        elif i == 2:
            flip("open_browser")
        elif i == 3:
            flip("remote_admin")
        elif i == 4:
            v = tui.ask("TMDB key (free at themoviedb.org; empty = remove)", cfg.get("tmdb_key"))
            if v is not None:
                cfg.set("tmdb_key", v.strip())
        elif i == 5:
            print()
            firewall_command()
            tui.pause()


def main_menu():
    pos = 0
    while True:
        folder_ok = os.path.isdir(cfg.movies_dir)
        header = [
            f"{tui.dim('Movies')}   {short(cfg.movies_dir) if cfg.movies_dir else 'not set'}" + ("" if folder_ok else "  " + tui.red("(folder not found)")),
            f"{tui.dim('Port')}     {cfg.port}",
        ]
        items = [("Start", "run the server"), ("Movie folder", "change"), ("Settings", ""), ("Help", ""), ("Quit", "")]
        i = tui.menu(f"LocalFlix {VERSION}", items, header=header, footer="Up/Down to move, Enter to choose", start=pos)
        if i is None or i == 4:
            tui.clear()
            return False
        pos = i
        if i == 0:
            if not folder_ok:
                print("\n  Choose your movie folder first.")
                tui.pause()
                pos = 1
                continue
            return True
        if i == 1:
            v = tui.ask("Full path of your movie folder", cfg.movies_dir)
            if v is not None:
                found = check_folder(v)
                if found:
                    set_movie_folder(found)
                else:
                    tui.pause()
        elif i == 2:
            settings_menu()
        elif i == 3:
            help_screen()


def help_screen():
    tui.clear()
    print(f"""
  {tui.bold('How it works')}

  1. Pick your movie folder and choose Start.
  2. On a phone, tablet or TV on the same Wi-Fi, open the address it shows.
     The LocalFlix TV app finds the computer by itself.
  3. Press Ctrl+C in this window to stop.

  {tui.bold('Skip the menu')}

    py localflix.py start                 start right away
    py localflix.py --movies D:\\Films      use another folder for this run
    py localflix.py --help                every option

  {tui.dim('Project: https://github.com/Huerte/LocalFlix')}
  {tui.dim('Support: https://ko-fi.com/huerte')}
""")
    tui.pause()


# --------------------------------------------------------------------------- running the server
def run_server():
    from lf.server import create_app, lan_addresses, start_discovery, start_mdns
    app = create_app()
    count = len(app.services["lib"].scan(force=True))
    port = cfg.port
    tui.clear() if tui.interactive() else None
    print(f"\n  {tui.bold('LocalFlix ' + VERSION)} {tui.green('is running')}\n")
    print(f"  This computer     http://localhost:{port}")
    if cfg.host != "127.0.0.1":
        _keep = start_mdns(port)   # noqa: F841  (must stay referenced while running)
        ips = lan_addresses()
        for i, ip in enumerate(ips):
            print(f"  {'Phone or TV' if i == 0 else 'Other network':<16}  http://{ip}:{port}")
        start_discovery(port)
    print()
    print(f"  Movies     {short(cfg.movies_dir, 60)}  ({count} found)")
    sd = cfg.subtitle_dirs
    if sd:
        print(f"  Subtitles  {short(sd[0], 60)}  ({len(app.services['subs'].entries)} files)")
    notes = []
    if not app.services["media"].available:
        notes.append("ffmpeg was not found. Some formats may not play, and no embedded subtitles. It is optional.")
    if os.name == "nt" and cfg.host != "127.0.0.1":
        notes.append("Other devices cannot connect?  Run once:  py localflix.py firewall")
    for n in notes:
        print(f"\n  {tui.dim(n)}")
    print(f"\n  {tui.dim('Press Ctrl+C to stop.')}\n")
    if cfg.open_browser:
        threading.Timer(1.0, lambda: webbrowser.open(f"http://localhost:{port}")).start()

    logging.getLogger("werkzeug").setLevel(logging.ERROR)
    try:
        import flask.cli
        flask.cli.show_server_banner = lambda *a, **k: None
    except Exception:
        pass
    try:
        try:
            from waitress import serve
        except ImportError:
            app.run(host=cfg.host, port=port, threaded=True, debug=False)
        else:
            logging.getLogger("waitress").setLevel(logging.ERROR)
            serve(app, host=cfg.host, port=port, threads=48, channel_timeout=300, ident="LocalFlix")
    except OSError as exc:
        print(f"  Could not start on port {port}: {exc}")
        print("  Another program may be using it. Try another port:  py localflix.py start --port 8090")
        sys.exit(1)


def main():
    args = parse_args()
    cfg.load()
    command = "firewall" if args.firewall else args.command
    # Options from the command line apply to this run only.
    if args.movies:
        cfg.set("movies_dir", os.path.expanduser(args.movies), persist=False)
        if not args.subtitles:
            guess = os.path.join(os.path.expanduser(args.movies), "subtitle")
            cfg.set("subtitle_dir", guess if os.path.isdir(guess) else "", persist=False)
    if args.subtitles:
        cfg.set("subtitle_dir", os.path.expanduser(args.subtitles), persist=False)
    if args.tmdb_key:
        cfg.set("tmdb_key", args.tmdb_key.strip(), persist=False)
    if args.port:
        cfg.set("port", args.port, persist=False)
    if args.local_only:
        cfg.host = "127.0.0.1"
    if args.no_browser:
        cfg.set("open_browser", False, persist=False)
    if args.remote_admin:
        cfg.set("remote_admin", True, persist=False)

    if command == "firewall":
        sys.exit(0 if firewall_command() else 1)

    has_options = any((args.movies, args.subtitles, args.port, args.local_only, args.no_browser, args.remote_admin))
    show_menu = command == "menu" or (command is None and not has_options and tui.interactive())
    if not os.path.exists(cfg.path):
        cfg.save()
    if show_menu and not main_menu():
        return

    if not os.path.isdir(cfg.movies_dir):
        print(f"\n  Cannot find your movie folder: {cfg.movies_dir}")
        print('  Set it with:  py localflix.py --movies "D:\\Your\\Movies"   or open the menu:  py localflix.py\n')
        sys.exit(1)

    cfg.allow_remote_admin = bool(cfg.get("remote_admin"))
    cfg.open_browser = bool(cfg.get("open_browser"))
    run_server()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\n  Stopped.\n")
