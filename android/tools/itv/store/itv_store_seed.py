#!/usr/bin/env python3
"""Seed the 24 launch apps from PRD §7 as *unverified* catalog entries.

Unverified entries are never shown by the store client; run itv_store_verify.py with a real
APK (downloaded from the official distributor) to compute SHA-256 + signer digest and mark an
entry verified before it goes live.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
APPS = ROOT / "store" / "apps"

# (id, name, package, category, official page) — PRD §7 first-launch list, all redistributable.
SEED = [
    ("kodi", "Kodi", "org.xbmc.kodi", "media", "https://kodi.tv/download/android/"),
    ("vlc", "VLC", "org.videolan.vlc", "media", "https://www.videolan.org/vlc/download-android.html"),
    ("mpv", "mpv-android", "is.xyz.mpv", "media", "https://github.com/mpv-android/mpv-android"),
    ("nextplayer", "Next Player", "dev.anilbeesetti.nextplayer", "media", "https://github.com/anilbeesetti/nextplayer"),
    ("materialfiles", "Material Files", "me.zhanghai.android.files", "tools", "https://github.com/zhanghai/MaterialFiles"),
    ("simplegallery", "Simple Gallery", "com.simplemobiletools.gallery.pro", "media", "https://github.com/SimpleMobileTools/Simple-Gallery"),
    ("ankidroid", "AnkiDroid", "com.ichi2.anki", "read", "https://github.com/ankidroid/Anki-Android"),
    ("retroarch", "RetroArch", "com.retroarch", "game", "https://www.retroarch.com/?page=platforms"),
    ("ppsspp", "PPSSPP", "org.ppsspp.ppsspp", "game", "https://www.ppsspp.org/download/"),
    ("dolphin", "Dolphin", "org.dolphinemu.dolphinemu", "game", "https://dolphin-emu.org/download/"),
    ("scummvm", "ScummVM", "org.scummvm.scummvm", "game", "https://www.scummvm.org/downloads/"),
    ("supertuxkart", "SuperTuxKart", "org.supertuxkart.stk", "game", "https://github.com/supertuxkart/stk-code"),
    ("openttd", "OpenTTD", "org.openttd.sdl", "game", "https://www.openttd.org/downloads/openttd-releases/latest"),
    ("vanillamusic", "Vanilla Music", "ch.blinkenlights.android.vanilla", "music", "https://github.com/vanilla-music/vanilla"),
    ("phonograph", "Phonograph", "com.kabouzeid.gramophone", "music", "https://github.com/Kabouzeid/Phonograph"),
    ("retromusic", "Retro Music", "code.name.monkey.retromusic", "music", "https://github.com/RetroMusicPlayer/RetroMusicPlayer"),
    ("koreader", "KOReader", "org.koreader.launcher", "read", "https://github.com/koreader/koreader/releases"),
    ("mihon", "Mihon", "app.mihon", "read", "https://github.com/mihonapp/mihon"),
    ("kdeconnect", "KDE Connect", "org.kde.kdeconnect_tp", "tools", "https://invent.kde.org/network/kdeconnect-android"),
    ("wifianalyzer", "WiFiAnalyzer", "com.vrem.wifianalyzer", "tools", "https://github.com/VREMSoftwareDevelopment/WiFiAnalyzer"),
    ("breezyweather", "Breezy Weather", "org.breezyweather", "tools", "https://github.com/breezy-weather/breezy-weather"),
    ("itvremote", "ITV Remote", "org.itv.remote", "tools", "in-repo"),
    ("simplecalendar", "Simple Calendar", "com.simplemobiletools.calendar.pro", "eff", "https://github.com/SimpleMobileTools/Simple-Calendar"),
    ("habitica", "Habitica", "com.habitrpg.android.habitica", "eff", "https://github.com/HabitRPG/habitica-android"),
]


def main():
    APPS.mkdir(parents=True, exist_ok=True)
    for app_id, name, pkg, cat, page in SEED:
        p = APPS / (app_id + ".json")
        if p.exists():
            continue  # never clobber a verified entry
        entry = {
            "id": app_id,
            "name": name,
            "package": pkg,
            "category": cat,
            "version_name": "",
            "version_code": 0,
            "min_sdk": 14,
            "abis": [],
            "required_features": [],
            "size": 0,
            "sha256": "",
            "url": "",
            "signer_sha256": "",
            "official_page": page,
            "verified": False,
            "note": "pending verification: run itv_store_verify.py with the official APK",
        }
        p.write_text(json.dumps(entry, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("seed entries:", len(list(APPS.glob("*.json"))))


if __name__ == "__main__":
    main()