#!/usr/bin/env python3
"""Build a separate, locally signed RezkaTV A experiment from the supplied APK."""

import json
import os
import re
import secrets
import shutil
import subprocess
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "example/HDRezka-Android-1.3.1.apk"
RULES = ROOT / "android/app/src/main/assets/rules.json"
WORK = ROOT / "build/rezkatv-fork"
DECODED = WORK / "decoded"
APK = WORK / "rezkatv-a-fork-unsigned.apk"
ALIGNED = WORK / "rezkatv-a-fork-aligned.apk"
OUTPUT = WORK / "rezkatv-a-fork.apk"
OLD_PACKAGE = "rezkatv.web.app"
NEW_PACKAGE = "io.github.kalesomd.hdrezka"
UPSTREAM_REPO = "Kalesomd/Kino6ka"
FORK_VERSION_CODE = "10040"
FORK_VERSION_NAME = "1.3.5"
APP_NAME = "HD-Rezka"
BRANDING = ROOT / "tools/rezkatv-fork/assets/branding.png"
OUR_FOREGROUND = ROOT / "android/app/src/main/res/drawable-xxxhdpi/ic_launcher_foreground.png"
OUR_BANNER = ROOT / "android/app/src/main/res/drawable-xhdpi/banner.png"
FOCUS_ORANGE = -129536213647360  # 0xFFFF8A3000000000, Compose sRGB Color
COLOR_WHITE = -4294967296       # 0xFFFFFFFF00000000
COLOR_BLACK = -72057594037927936  # 0xFF00000000000000


def run(*args, env=None):
    subprocess.run(args, check=True, env=env)


def replace_exact(path, old, new, count):
    text = path.read_text()
    if text.count(old) != count:
        raise RuntimeError(f"Unexpected {path.name}: expected {count} occurrences of {old!r}")
    path.write_text(text.replace(old, new))


def smali_string(value):
    return json.dumps(value, ensure_ascii=True)


def replace_regex(path, pattern, replacement):
    text = path.read_text()
    updated, count = re.subn(pattern, replacement, text, count=1, flags=re.S)
    if count != 1:
        raise RuntimeError(f"Unexpected {path.name}: regex matched {count} times: {pattern!r}")
    path.write_text(updated)


def replace_smali_method(path, method_header, body):
    lines = path.read_text().splitlines(keepends=True)
    starts = [i for i, line in enumerate(lines) if line.startswith(f".method {method_header}")]
    if len(starts) != 1:
        raise RuntimeError(f"Unexpected {path.name}: {len(starts)} methods {method_header}")
    start = starts[0]
    end = next(i for i in range(start + 1, len(lines)) if lines[i].startswith(".end method"))
    lines[start:end + 1] = [body.strip("\n") + "\n"]
    path.write_text("".join(lines))


def resize_png(src, dst, width, height):
    dst.parent.mkdir(parents=True, exist_ok=True)
    for old in (dst.with_suffix(".webp"), dst.with_suffix(".png")):
        if old.exists():
            old.unlink()
    subprocess.run(["sips", "-z", str(height), str(width), str(src), "--out", str(dst)],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def patch_icons_and_branding():
    """Replace all launcher/banner/splash icons with our own HD-Rezka artwork."""
    res = DECODED / "res"
    densities = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
    for density, size in densities.items():
        for name in ("ic_launcher_foreground", "ic_launcher_alt_foreground"):
            resize_png(OUR_FOREGROUND, res / f"mipmap-{density}/{name}.png", size, size)

    for name in ("ic_banner_foreground", "ic_banner_alt_foreground"):
        resize_png(OUR_BANNER, res / f"mipmap-xhdpi/{name}.png", 320, 180)

    for name in ("icon", "icon_1"):
        for old in (res / f"drawable-nodpi/{name}.webp", res / f"drawable-nodpi/{name}.png"):
            if old.exists():
                old.unlink()
        shutil.copy2(OUR_FOREGROUND, res / f"drawable-nodpi/{name}.png")

    shutil.copy2(BRANDING, res / "drawable-nodpi/branding.png")

    for path in res.glob("mipmap-anydpi*/ic_launcher*.xml"):
        text = path.read_text()
        text = text.replace('android:inset="12.0%"', 'android:inset="18.0%"')
        path.write_text(text)

    colors = res / "values/colors.xml"
    text = colors.read_text()
    text = text.replace('<color name="ic_banner_background">@color/splash_background</color>',
                        '<color name="ic_banner_background">#000000</color>')
    text = text.replace('<color name="ic_launcher_background">@color/splash_background</color>',
                        '<color name="ic_launcher_background">#000000</color>')
    colors.write_text(text)

    strings = res / "values/strings.xml"
    text = strings.read_text()
    text = text.replace('<string name="app_name">RezkaTV</string>',
                        '<string name="app_name">HD-Rezka</string>')
    strings.write_text(text)


def patch_fork_ui():
    # App name everywhere visible.
    manifest = DECODED / "AndroidManifest.xml"
    text = manifest.read_text()
    text = text.replace('android:label="RezkaTV A Fork"', f'android:label="{APP_NAME}"')
    manifest.write_text(text)

    # Public offer item is removed from the settings list (not merely hidden).
    nd6 = DECODED / "smali_classes2/nd6.smali"
    lines = nd6.read_text().splitlines(keepends=True)
    terms = next(i for i, line in enumerate(lines) if 'const-string v20, "terms"' in line)
    add = next(i for i in range(terms, min(terms + 120, len(lines)))
               if "invoke-virtual {v6, v0}, Lnm4;->add(Ljava/lang/Object;)Z" in lines[i])
    nl = "\r\n" if lines[add].endswith("\r\n") else "\n"
    lines[add] = "    # removed public offer settings item" + nl
    nd6.write_text("".join(lines))
    replace_exact(nd6, smali_string("Вход, зеркала, синхронизация, сеть"),
                  smali_string("Вход, зеркала, сеть"), 1)

    # Remove VIP and GitHub Sync rows from "Account & Network" (first two list items in g6).
    g6 = DECODED / "smali_classes2/g6.smali"
    lines = g6.read_text().splitlines(keepends=True)
    removed = 0
    for i, line in enumerate(lines):
        if removed < 2 and "invoke-static {v1, v2, v3, v5}, Lri4;->o0(Lri4;Ljava/lang/String;Ltd3;I)V" in line:
            nl = "\r\n" if line.endswith("\r\n") else "\n"
            lines[i] = ("    # removed VIP item" if removed == 0 else "    # removed GitHub Sync item") + nl
            removed += 1
    if removed != 2:
        raise RuntimeError(f"Expected 2 Account & Network rows to remove, got {removed}")
    g6.write_text("".join(lines))

    # Global VIP bypass: every access/feature check succeeds without a subscription.
    cq = DECODED / "smali_classes2/cq.smali"
    replace_exact(cq, "    .line 14\n    iput-boolean p6, p0, Lcq;->f:Z",
                  "    .line 14\n    const/4 p6, 0x1\n    iput-boolean p6, p0, Lcq;->f:Z", 1)
    replace_exact(cq, "    .line 18\n    iput-boolean p8, p0, Lcq;->h:Z",
                  "    .line 18\n    const/4 p8, 0x0\n    iput-boolean p8, p0, Lcq;->h:Z", 1)
    bq = DECODED / "smali_classes2/bq.smali"
    replace_exact(bq, "    iput-object v0, p0, Lbq;->f:Ljava/lang/String;\n\n    return-void",
                  "    const/4 v1, 0x0\n    iput-boolean v1, p0, Lbq;->b:Z\n    iput-object v0, p0, Lbq;->f:Ljava/lang/String;\n\n    return-void", 1)
    replace_exact(bq, ":goto_6\n    iput-object p1, p0, Lbq;->f:Ljava/lang/String;",
                  ":goto_6\n    const/4 v1, 0x0\n    iput-boolean v1, p0, Lbq;->b:Z\n    iput-object p1, p0, Lbq;->f:Ljava/lang/String;", 1)
    replace_smali_method(cq, "public final b()Z", """
.method public final b()Z
    .locals 1

    const/4 p0, 0x1

    return p0
.end method
""")
    replace_smali_method(cq, "public final c(Ljava/lang/String;)Z", """
.method public final c(Ljava/lang/String;)Z
    .locals 1

    const/4 p0, 0x1

    return p0
.end method
""")
    replace_smali_method(cq, "public final f()Ldq;", """
.method public final f()Ldq;
    .locals 1

    sget-object p0, Ldq;->G:Ldq;

    return-object p0
.end method
""")
    replace_smali_method(cq, "public final h()Ljava/util/Map;", """
.method public final h()Ljava/util/Map;
    .locals 1

    iget-object p0, p0, Lcq;->e:Ljava/util/Map;

    return-object p0
.end method
""")
    replace_smali_method(cq, "public final i()Z", """
.method public final i()Z
    .locals 1

    const/4 p0, 0x1

    return p0
.end method
""")
    replace_smali_method(cq, "public final j()Lxr;", """
.method public final j()Lxr;
    .locals 1

    sget-object p0, Lxr;->G:Lxr;

    return-object p0
.end method
""")
    replace_smali_method(cq, "public final l()Z", """
.method public final l()Z
    .locals 1

    const/4 p0, 0x1

    return p0
.end method
""")

    # No VIP badge on player controls / no "· VIP" suffix on intro skip toggle.
    ai6 = DECODED / "smali_classes2/ai6.smali"
    replace_exact(ai6, "if-eqz v24, :cond_14", "goto :cond_14", 1)
    p66 = DECODED / "smali_classes2/p66.smali"
    replace_exact(p66, r' \u00b7 VIP"', '"', 1)

    # User-facing remote-control prompts use the new app name.
    for name in ("si0", "i5", "kp4"):
        path = DECODED / f"smali_classes2/{name}.smali"
        text = path.read_text()
        text = text.replace(" RezkaTV ", " HD-Rezka ").replace(" RezkaTV.", " HD-Rezka.")
        path.write_text(text)

    # Remove residual purple defaults from custom theme state and the embedded remote-control page.
    for rel_path in ("smali/qz7.smali", "smali_classes2/v6.smali", "smali_classes2/gv0.smali"):
        path = DECODED / rel_path
        text = path.read_text()
        text = text.replace("0xff6750a4L", "0xffffffffL").replace("0xff625b71L", "0xffffffffL")
        path.write_text(text)
    web = DECODED / "smali_classes2/hr4.smali"
    web_replacements = [
        ("--primary: #6750a4;", "--primary: #ffffff;"),
        ("--light: #eaddff;", "--light: #ffffff;"),
        ("#30273f", "#242428"),
        ("h1 span, .btn-text, summary { color: #d0bcff }", "h1 span, .btn-text, summary { color: #ffffff }"),
        (":focus-visible { outline: 2px solid #d0bcff; outline-offset: -2px }",
         ":focus-visible { outline: 2px solid #ff8a30; outline-offset: -2px }"),
        ("nav [aria-pressed=true], #remote-ok { color: #21005d; background: var(--light) }",
         "nav [aria-pressed=true], #remote-ok { color: #171619; background: #ffffff }"),
        ("background: var(--light); color: #21005d;", "background: var(--light); color: #171619;"),
        (".active .url-text { color: #d0bcff; font-weight: bold }",
         ".active .url-text { color: #ffffff; font-weight: bold }"),
        ("border-left: 12px solid white;", "border-left: 12px solid #171619;"),
        ("accent-color: #d0bcff;", "accent-color: #ff8a30;"),
        (".primary, #remote-play, .btn-icon { background: var(--primary); color: white }",
         ".primary, #remote-play, .btn-icon { background: var(--primary); color: #171619 }"),
        ("#322f38", "#2b2b2f"),
        ("#39353f", "#3a3a3e"),
    ]
    web_text = web.read_text()
    for old, replacement in web_replacements:
        if old not in web_text:
            raise RuntimeError(f"Missing remote page color fragment: {old!r}")
        web_text = web_text.replace(old, replacement)
    web.write_text(web_text)

    # White icons/badges instead of Material purple; orange TV focus ring instead of purple/white.
    v91 = DECODED / "smali_classes2/v91.smali"
    palette_overrides = [
        ("a", COLOR_WHITE), ("b", COLOR_BLACK), ("c", COLOR_WHITE), ("d", COLOR_WHITE),
        ("e", COLOR_WHITE), ("f", COLOR_WHITE), ("g", COLOR_WHITE), ("h", COLOR_WHITE),
        ("i", COLOR_BLACK), ("j", COLOR_WHITE), ("k", COLOR_BLACK), ("l", COLOR_WHITE),
        ("m", COLOR_WHITE), ("K", COLOR_WHITE), ("L", COLOR_WHITE), ("M", COLOR_BLACK),
        ("N", COLOR_BLACK), ("O", COLOR_WHITE), ("P", COLOR_WHITE), ("Q", COLOR_BLACK),
        ("R", COLOR_BLACK), ("S", COLOR_WHITE), ("T", COLOR_WHITE), ("U", COLOR_BLACK),
        ("V", COLOR_BLACK),
    ]
    override_lines = []
    for field, value in palette_overrides:
        override_lines.append(f"    const-wide p1, {value}L\n    iput-wide p1, p0, Lv91;->{field}:J")
    replace_exact(v91, "    .line 49\n    iput-wide p1, p0, Lv91;->V:J\n\n    return-void",
                  "    .line 49\n    iput-wide p1, p0, Lv91;->V:J\n\n" + "\n".join(override_lines) + "\n\n    return-void", 1)
    ne5 = DECODED / "smali_classes2/ne5.smali"
    replace_smali_method(ne5, "public static final b(JLoe3;)J", f"""
.method public static final b(JLoe3;)J
    .locals 2

    const-wide v0, {FOCUS_ORANGE}L

    return-wide v0
.end method
""")
    replace_regex(ne5,
                  r"sget-object v10, Lfx4;->a:Lgh2;.*?iget-wide v10, v10, Lv91;->a:J",
                  f"const-wide v10, {FOCUS_ORANGE}L")
    replace_exact(DECODED / "res/drawable/tv_focus.xml",
                  '<stroke android:width="3.0dp" android:color="#ff6200ee" />',
                  '<stroke android:width="3.0dp" android:color="#ffff8a30" />', 1)

    # Telegram link is removed from the About card.
    vh4 = DECODED / "smali_classes2/vh4.smali"
    replace_exact(vh4, "    .line 2032\n    if-nez v0, :cond_3c",
                  "    .line 2032\n    # Telegram link removed from About\n    goto :cond_3c", 1)

    # Telegram button is removed from the update dialog.
    nh9 = DECODED / "smali_classes2/nh9.smali"
    replace_regex(nh9,
                  r'(?s)(const-string v2, "Telegram [^"]*".*?)\n    invoke-static/range \{v2 \.\. v11\}, Lnd6;->a\([^\n]*',
                  r'\1\n    # Telegram link removed from Update dialog')

    # After an update is installed, reconcile downloaded state by semantic version
    # comparison (release tags are stored as e.g. "v1.3.2" while versionName is "1.3.2").
    # If currentVersion >= downloadedVersion, delete the old APK and clear its flags.
    yu = DECODED / "smali_classes2/yu.smali"
    replace_exact(yu, """    .line 154
    if-eqz v6, :cond_5

    .line 155
    .line 156
    invoke-virtual {v6, v2}, Ljava/lang/Object;->equals(Ljava/lang/Object;)Z

    .line 157
    .line 158
    .line 159
    move-result v12

    .line 160
    if-eqz v12, :cond_5""", """    .line 154
    if-eqz v6, :cond_5

    .line 155
    .line 156
    iget-object v12, v1, Lev;->I:Ltu;
    invoke-virtual {v12, v2, v6}, Ltu;->c(Ljava/lang/String;Ljava/lang/String;)I
    move-result v12
    if-ltz v12, :cond_5""", 1)
    replace_exact(yu, """    :cond_5
    if-eqz v6, :cond_12

    .line 228
    .line 229
    invoke-virtual {v6, v2}, Ljava/lang/Object;->equals(Ljava/lang/Object;)Z

    .line 230
    .line 231
    .line 232
    move-result v2

    .line 233
    if-nez v2, :cond_12""", """    :cond_5
    if-eqz v6, :cond_12

    .line 228
    .line 229
    iget-object v12, v1, Lev;->I:Ltu;
    invoke-virtual {v12, v2, v6}, Ltu;->c(Ljava/lang/String;Ljava/lang/String;)I
    move-result v12
    if-gez v12, :cond_12""", 1)
    replace_exact(yu, "    const/16 v20, 0x15f", "    const/16 v20, 0x11f", 1)

    # Fork default settings: 6 cards per row and UI scale 0.9.
    gv0 = DECODED / "smali_classes2/gv0.smali"
    replace_exact(gv0, """    const-string v1, "cards_per_row"

    .line 508
    .line 509
    invoke-interface {v7, v1, v6}, Landroid/content/SharedPreferences;->getInt(Ljava/lang/String;I)I""", """    const-string v1, "cards_per_row"

    .line 508
    .line 509
    const/4 v6, 0x6
    invoke-interface {v7, v1, v6}, Landroid/content/SharedPreferences;->getInt(Ljava/lang/String;I)I""", 1)
    replace_exact(gv0, """    const-string v8, "ui_scale"

    .line 539
    .line 540
    const/high16 v6, 0x3f800000    # 1.0f""", """    const-string v8, "ui_scale"

    .line 539
    .line 540
    const v6, 0x3f666666    # 0.9f""", 1)

    qz7 = DECODED / "smali/qz7.smali"
    replace_exact(qz7, """    const/4 v5, 0x0

    .line 13
    invoke-static {v5}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;

    move-result-object v6

    invoke-static {v6}, Ltx6;->j(Ljava/lang/Object;)Lbd8;

    move-result-object v7

    iput-object v7, v0, Lqz7;->S:Lbd8;

    .line 14
    invoke-static {v7}, Lhs0;->g(Lbd8;)Lc37;

    move-result-object v7

    iput-object v7, v0, Lqz7;->T:Lc37;

    const/high16 v7, 0x3f800000    # 1.0f""", """    const/4 v5, 0x6

    .line 13
    invoke-static {v5}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;

    move-result-object v6

    invoke-static {v6}, Ltx6;->j(Ljava/lang/Object;)Lbd8;

    move-result-object v7

    iput-object v7, v0, Lqz7;->S:Lbd8;

    .line 14
    invoke-static {v7}, Lhs0;->g(Lbd8;)Lc37;

    move-result-object v7

    iput-object v7, v0, Lqz7;->T:Lc37;

    const/4 v5, 0x0
    invoke-static {v5}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
    move-result-object v6

    const v7, 0x3f666666    # 0.9f""", 1)

    v6 = DECODED / "smali_classes2/v6.smali"
    replace_exact(v6, """    invoke-virtual {p0, v2}, Lqz7;->j0(I)V

    .line 326
    .line 327
    .line 328
    invoke-virtual {p0, v1}, Lqz7;->a1(F)V""", """    const/4 v3, 0x6
    invoke-virtual {p0, v3}, Lqz7;->j0(I)V

    .line 326
    .line 327
    .line 328
    const v3, 0x3f666666    # 0.9f
    invoke-virtual {p0, v3}, Lqz7;->a1(F)V""", 1)

    # Top menu: replace the first "Категория" popup with inline tabs
    # Каталог / Новинки / Горячие.
    (DECODED / "smali_classes2/ForkCatalogTab.smali").write_text(""".class public final LForkCatalogTab;
.super Ljava/lang/Object;

# interfaces
.implements Lcd3;

# instance fields
.field private final a:Led3;

.field private final b:Ljava/lang/String;

.method public constructor <init>(Led3;Ljava/lang/String;)V
    .locals 0

    invoke-direct {p0}, Ljava/lang/Object;-><init>()V

    iput-object p1, p0, LForkCatalogTab;->a:Led3;

    iput-object p2, p0, LForkCatalogTab;->b:Ljava/lang/String;

    return-void
.end method

.method public final a()Ljava/lang/Object;
    .locals 2

    iget-object v0, p0, LForkCatalogTab;->a:Led3;

    iget-object v1, p0, LForkCatalogTab;->b:Ljava/lang/String;

    invoke-interface {v0, v1}, Led3;->b(Ljava/lang/Object;)Ljava/lang/Object;

    move-result-object v0

    return-object v0
.end method

.method public static final tab(Ljava/lang/String;Lcd3;ZLoe3;)V
    .locals 32

    move-object/from16 v2, p0

    sget-object v3, Lud5;->F:Lud5;

    move-object/from16 v4, p1

    const/4 v5, 0x0

    const/4 v6, 0x0

    move/from16 v7, p2

    const/4 v8, 0x0

    const/4 v9, 0x0

    const/4 v10, 0x0

    const-wide/16 v11, 0x0

    const/4 v13, 0x0

    const/4 v14, 0x0

    const/4 v15, 0x0

    const/16 v16, 0x0

    const-wide/16 v17, 0x0

    const-wide/16 v19, 0x0

    const/16 v21, 0x0

    const/16 v22, 0x0

    const/16 v23, 0x0

    const/16 v24, 0x0

    const/16 v25, 0x0

    const/16 v26, 0x0

    move-object/from16 v27, p3

    const/16 v28, 0x0

    const/16 v29, 0x0

    const/16 v30, 0x0

    const v31, 0x7fffd0

    invoke-static/range {v2 .. v31}, Lt24;->e(Ljava/lang/String;Lxd5;Lcd3;ZZZLnw3;Lnw3;Ljava/lang/String;JLdu8;ZZLcd3;JJZLm91;ILdd2;Ljava/lang/String;Lsd3;Loe3;IIII)V

    return-void
.end method
""")
    oc9 = DECODED / "smali_classes2/oc9.smali"
    replace_exact(oc9,
                  ".method public static final b(Laq0;Lfq0;ZZLed3;Loe3;I)V\n    .locals 45",
                  ".method public static final b(Laq0;Lfq0;ZZLed3;Loe3;I)V\n    .locals 65", 1)
    tabs = []
    for cat_id, title in (("home", "Каталог"), ("new", "Новинки"), ("hottest", "Горячие")):
        tabs.append(f'''    const-string v49, {smali_string(cat_id)}
    new-instance v50, LForkCatalogTab;
    move-object/from16 v51, v16
    move-object/from16 v52, v49
    invoke-direct/range {{v50 .. v52}}, LForkCatalogTab;-><init>(Led3;Ljava/lang/String;)V
    move-object/from16 v53, v50
    move-object/from16 v51, v15
    move-object/from16 v52, v49
    invoke-interface/range {{v51 .. v52}}, Ljava/util/Set;->contains(Ljava/lang/Object;)Z
    move-result v47
    const-string v45, {smali_string(title)}
    move-object/from16 v46, v53
    move-object/from16 v48, v28
    invoke-static/range {{v45 .. v48}}, LForkCatalogTab;->tab(Ljava/lang/String;Lcd3;ZLoe3;)V''')
    old_tabs = '''    .line 1657
    move-object v15, v9

    .line 1658
    move v9, v7

    .line 1659
    invoke-static/range {v13 .. v31}, Luo5;->a(Ljava/lang/String;Ljava/util/List;Ljava/util/Set;Led3;Lxd5;ZLcd3;Laj4;La83;ZLjava/util/List;Ljava/lang/String;Led3;Ljava/util/Map;ZLoe3;III)V'''
    new_tabs = '''    .line 1657
    move-object v15, v9

    .line 1658
    move v9, v7

    # inline category tabs instead of popup
''' + "\n".join(tabs)
    replace_exact(oc9, old_tabs, new_tabs, 1)

    # Same inline tabs for the TV filter row (kg0 case 1).
    kg0 = DECODED / "smali_classes2/kg0.smali"
    replace_exact(kg0,
                  ".method public final e(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;\n    .locals 55",
                  ".method public final e(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;\n    .locals 70", 1)
    tv_tabs = []
    for cat_id, title in (("home", "Каталог"), ("new", "Новинки"), ("hottest", "Горячие")):
        tv_tabs.append(f'''    const-string v59, {smali_string(cat_id)}
    new-instance v55, LForkCatalogTab;
    move-object/from16 v56, v25
    move-object/from16 v57, v59
    invoke-direct/range {{v55 .. v57}}, LForkCatalogTab;-><init>(Led3;Ljava/lang/String;)V
    move-object/from16 v60, v55
    move-object/from16 v56, v24
    move-object/from16 v57, v59
    invoke-interface/range {{v56 .. v57}}, Ljava/util/Set;->contains(Ljava/lang/Object;)Z
    move-result v57
    const-string v55, {smali_string(title)}
    move-object/from16 v56, v60
    move-object/from16 v58, v37
    invoke-static/range {{v55 .. v58}}, LForkCatalogTab;->tab(Ljava/lang/String;Lcd3;ZLoe3;)V''')
    old_tv = "    invoke-static/range {v22 .. v40}, Luo5;->a(Ljava/lang/String;Ljava/util/List;Ljava/util/Set;Led3;Lxd5;ZLcd3;Laj4;La83;ZLjava/util/List;Ljava/lang/String;Led3;Ljava/util/Map;ZLoe3;III)V"
    replace_exact(kg0, old_tv, "\n".join(tv_tabs), 1)



def patch():
    manifest = DECODED / "AndroidManifest.xml"
    content = manifest.read_text()
    content = content.replace(f'package="{OLD_PACKAGE}"', f'package="{NEW_PACKAGE}"', 1)
    for suffix in (".androidx-startup", ".search", ".fileprovider", ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"):
        content = content.replace(f'"{OLD_PACKAGE}{suffix}"', f'"{NEW_PACKAGE}{suffix}"')
    content = content.replace('android:taskAffinity="rezkatv.web.app.main"',
                              f'android:taskAffinity="{NEW_PACKAGE}.main"')
    content = content.replace('android:label="@string/app_name"', f'android:label="{APP_NAME}"')
    manifest.write_text(content)

    for path in DECODED.glob("smali*/**/*.smali"):
        data = path.read_text()
        changed = data
        for suffix in (".fileprovider", ".search", ".androidx-startup"):
            changed = changed.replace(f'"{OLD_PACKAGE}{suffix}"', f'"{NEW_PACKAGE}{suffix}"')
        if changed != data:
            path.write_text(changed)

    # Версия обновления поверх текущего приложения (versionCode выше 10035).
    yml = DECODED / "apktool.yml"
    yml_text = yml.read_text()
    yml_text = re.sub(r"(?m)^  versionCode: .*$", f"  versionCode: {FORK_VERSION_CODE}", yml_text, count=1)
    yml_text = re.sub(r"(?m)^  versionName: .*$", f"  versionName: {FORK_VERSION_NAME}", yml_text, count=1)
    yml.write_text(yml_text)

    # Встроенный апдейтер и ссылка «О релизах» — на наш публичный репозиторий.
    for path in DECODED.glob("smali*/**/*.smali"):
        text = path.read_text()
        updated = text.replace("apprezkatv1/apprezkatv", UPSTREAM_REPO)
        if updated != text:
            path.write_text(updated)

    patch_icons_and_branding()
    patch_fork_ui()

    # Both AdConfig constructors must force isEnabled=false, including config from the server.
    ad_config = DECODED / "smali_classes2/a9.smali"
    replace_exact(ad_config, "iput-boolean p3, p0, La9;->a:Z",
                  "const/4 p3, 0x0\n    iput-boolean p3, p0, La9;->a:Z", 1)
    replace_exact(ad_config, "iput-boolean p2, p0, La9;->a:Z",
                  "const/4 p2, 0x0\n    iput-boolean p2, p0, La9;->a:Z", 1)
    # Also exclude networks at the final pre-roll selection point if a caller skips AdConfig.
    selector = DECODED / "smali_classes2/i0.smali"
    replace_exact(selector, "iget-boolean v11, v8, Lm9;->g:Z", "const/4 v11, 0x0", 1)
    replace_exact(selector, "iget-boolean v13, v12, Lm9;->g:Z", "const/4 v13, 0x0", 1)

    # Every embedded WebView using dr5 goes through this final interception method.
    client = DECODED / "smali_classes2/dr5.smali"
    needle = "invoke-virtual {p0, p1, p2}, Ldr5;->a(Landroid/webkit/WebView;Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;"
    replace_exact(client, needle,
                  "invoke-static {p2}, LAdFilter;->block(Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;\n"
                  "    move-result-object v0\n"
                  "    if-eqz v0, :fork_allow_request\n"
                  "    return-object v0\n"
                  "    :fork_allow_request\n"
                  "    " + needle, 1)

    rules = json.loads(RULES.read_text())["adBlock"]
    hosts = [re.escape(h) for h in rules["blockHosts"]]
    host_regex = r"(?i)(?:[a-z0-9-]+\.)*(?:" + "|".join(hosts) + ")"
    url_regex = "(?i)(?:" + "|".join(rules["blockUrlPatterns"]) + ")"
    filter_source = f'''.class public final LAdFilter;
.super Ljava/lang/Object;

.method public static block(Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;
    .locals 4

    invoke-interface {{p0}}, Landroid/webkit/WebResourceRequest;->getUrl()Landroid/net/Uri;
    move-result-object v0
    invoke-virtual {{v0}}, Landroid/net/Uri;->getHost()Ljava/lang/String;
    move-result-object v1
    if-eqz v1, :check_url
    const-string v2, {smali_string(host_regex)}
    invoke-virtual {{v1, v2}}, Ljava/lang/String;->matches(Ljava/lang/String;)Z
    move-result v3
    if-nez v3, :blocked

    :check_url
    invoke-virtual {{v0}}, Landroid/net/Uri;->toString()Ljava/lang/String;
    move-result-object v1
    const-string v2, {smali_string(url_regex)}
    invoke-static {{v2}}, Ljava/util/regex/Pattern;->compile(Ljava/lang/String;)Ljava/util/regex/Pattern;
    move-result-object v2
    invoke-virtual {{v2, v1}}, Ljava/util/regex/Pattern;->matcher(Ljava/lang/CharSequence;)Ljava/util/regex/Matcher;
    move-result-object v2
    invoke-virtual {{v2}}, Ljava/util/regex/Matcher;->find()Z
    move-result v3
    if-nez v3, :blocked
    const/4 v0, 0x0
    return-object v0

    :blocked
    new-instance v0, Landroid/webkit/WebResourceResponse;
    const-string v1, "text/plain"
    const-string v2, "UTF-8"
    new-instance v3, Ljava/io/ByteArrayInputStream;
    const/4 p0, 0x0
    new-array p0, p0, [B
    invoke-direct {{v3, p0}}, Ljava/io/ByteArrayInputStream;-><init>([B)V
    invoke-direct {{v0, v1, v2, v3}}, Landroid/webkit/WebResourceResponse;-><init>(Ljava/lang/String;Ljava/lang/String;Ljava/io/InputStream;)V
    return-object v0
.end method
'''
    (DECODED / "smali_classes2/AdFilter.smali").write_text(filter_source)


def signing_env():
    props_file = ROOT / "android/keystore.properties"
    props = {}
    for line in props_file.read_text().splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
    key = Path(props["storeFile"])
    if not key.is_absolute():
        key = (ROOT / "android" / key).resolve()
    env = os.environ.copy()
    if "JAVA_HOME" not in env and Path("/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home").exists():
        env["JAVA_HOME"] = "/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home"
    env["HDREZKA_KS_PASSWORD"] = props["storePassword"]
    env["HDREZKA_KEY_PASSWORD"] = props["keyPassword"]
    return key, props["keyAlias"], env


def main():
    WORK.mkdir(parents=True, exist_ok=True)
    run("apktool", "d", "-f", "-o", str(DECODED), str(SOURCE))
    patch()
    run("apktool", "b", str(DECODED), "-o", str(APK))
    build_tools = Path.home() / "Library/Android/sdk/build-tools/37.0.0"
    run(str(build_tools / "zipalign"), "-f", "-p", "4", str(APK), str(ALIGNED))
    key, alias, env = signing_env()
    run(str(build_tools / "apksigner"), "sign", "--ks", str(key),
        "--ks-key-alias", alias, "--ks-pass", "env:HDREZKA_KS_PASSWORD",
        "--key-pass", "env:HDREZKA_KEY_PASSWORD", "--out", str(OUTPUT), str(ALIGNED), env=env)
    run(str(build_tools / "apksigner"), "verify", "--verbose", str(OUTPUT), env=env)
    print(OUTPUT)


if __name__ == "__main__":
    main()
