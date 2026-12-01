#!/usr/bin/env python3
"""Finanze Personali macOS updater. Standard library only."""
from __future__ import annotations
import datetime
import hashlib
import json
import logging
import os
from pathlib import Path, PurePosixPath
import shutil
import subprocess
import sys
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parent
APP = ROOT / "finanze_personali.py"
VERSION_FILE = ROOT / "version.txt"
LOG_FILE = ROOT / "updater_mac.log"
MANIFEST_URL = "https://raw.githubusercontent.com/Doms29/FinanzePersonali/main/version.json"
REPO_RAW = "https://raw.githubusercontent.com/Doms29/FinanzePersonali/main/"

logging.basicConfig(filename=LOG_FILE, level=logging.INFO,
                    format="%(asctime)s %(levelname)s %(message)s")

def fetch(url: str, timeout: int = 30) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "FinanzePersonali-Updater/1.0", "Cache-Control": "no-cache"})
    with urllib.request.urlopen(req, timeout=timeout) as response:
        return response.read()

def version_tuple(value: str):
    return tuple(int(part) for part in value.strip().split("."))

def safe_relative(name: str) -> Path:
    posix = PurePosixPath(name)
    if posix.is_absolute() or not name or any(part in ("", ".", "..") for part in posix.parts):
        raise ValueError("Percorso non consentito nel manifest: " + name)
    if name.lower() in ("finanze_personali.db", "updater_mac.log") or name.lower().endswith((".db", ".sqlite", ".sqlite3")):
        raise ValueError("Il manifest non può sostituire dati locali: " + name)
    return Path(*posix.parts)

def apply_updates():
    manifest = json.loads(fetch(MANIFEST_URL).decode("utf-8"))
    remote_version = str(manifest["version"])
    try:
        local_version = VERSION_FILE.read_text(encoding="ascii").strip()
    except OSError:
        local_version = "0.0.0"
    if version_tuple(remote_version) <= version_tuple(local_version):
        logging.info("Nessun aggiornamento: versione locale %s, remota %s", local_version, remote_version)
        return
    logging.info("Aggiornamento disponibile: %s -> %s", local_version, remote_version)
    stage = Path(tempfile.mkdtemp(prefix="FinanzePersonali-update-"))
    downloaded = []
    try:
        for name, metadata in manifest["files"].items():
            rel = safe_relative(name)
            target = stage / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            data = fetch(REPO_RAW + name)
            expected = str(metadata["sha256"]).lower()
            actual = hashlib.sha256(data).hexdigest()
            if actual != expected:
                raise RuntimeError("Verifica SHA-256 fallita per " + name)
            target.write_bytes(data)
            downloaded.append(rel)
        backup = ROOT / ("backup_update_" + datetime.datetime.now().strftime("%Y%m%d_%H%M%S"))
        backup.mkdir()
        applied = []
        try:
            for rel in downloaded:
                source = stage / rel
                destination = ROOT / rel
                destination.parent.mkdir(parents=True, exist_ok=True)
                if destination.exists():
                    saved = backup / rel
                    saved.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(destination, saved)
                shutil.copy2(source, destination)
                applied.append(rel)
            VERSION_FILE.write_text(remote_version + "\n", encoding="ascii")
        except Exception:
            logging.exception("Applicazione aggiornamento fallita; ripristino backup")
            for rel in reversed(applied):
                destination = ROOT / rel
                saved = backup / rel
                if saved.exists():
                    shutil.copy2(saved, destination)
                elif destination.exists():
                    destination.unlink()
            raise
        logging.info("Aggiornamento completato alla versione %s", remote_version)
        try:
            subprocess.run(["osascript", "-e",
                'display notification "Aggiornamento completato: versione ' + remote_version + '" with title "Finanze Personali"'],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5)
        except Exception:
            pass
    finally:
        shutil.rmtree(stage, ignore_errors=True)

def launch_app():
    if not APP.exists():
        raise FileNotFoundError("finanze_personali.py non trovato nella cartella: " + str(ROOT))
    # sys.executable is the same Python installation used by this updater.
    log = open(LOG_FILE, "a", encoding="utf-8")
    subprocess.Popen([sys.executable, str(APP)], cwd=str(ROOT),
                     stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT,
                     start_new_session=True, close_fds=True)
    logging.info("Applicazione avviata con %s", sys.executable)

def main():
    try:
        apply_updates()
    except Exception:
        logging.exception("Controllo aggiornamenti non riuscito; avvio la copia locale")
    try:
        launch_app()
    except Exception:
        logging.exception("Avvio applicazione fallito")
        try:
            subprocess.run(["osascript", "-e",
                'display dialog "Impossibile avviare Finanze Personali. Controlla updater_mac.log nella cartella del programma." buttons {"OK"} with title "Finanze Personali"'],
                timeout=10)
        except Exception:
            pass

if __name__ == "__main__":
    main()
