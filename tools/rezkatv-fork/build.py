#!/usr/bin/env python3
"""Build a separate, locally signed RezkaTV A experiment from the supplied APK."""

import json
import os
import re
import secrets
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
FORK_VERSION_CODE = "10036"
FORK_VERSION_NAME = "1.3.1"


def run(*args, env=None):
    subprocess.run(args, check=True, env=env)


def replace_exact(path, old, new, count):
    text = path.read_text()
    if text.count(old) != count:
        raise RuntimeError(f"Unexpected {path.name}: expected {count} occurrences of {old!r}")
    path.write_text(text.replace(old, new))


def smali_string(value):
    return json.dumps(value, ensure_ascii=True)


def patch():
    manifest = DECODED / "AndroidManifest.xml"
    content = manifest.read_text()
    content = content.replace(f'package="{OLD_PACKAGE}"', f'package="{NEW_PACKAGE}"', 1)
    for suffix in (".androidx-startup", ".search", ".fileprovider", ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"):
        content = content.replace(f'"{OLD_PACKAGE}{suffix}"', f'"{NEW_PACKAGE}{suffix}"')
    content = content.replace('android:taskAffinity="rezkatv.web.app.main"',
                              f'android:taskAffinity="{NEW_PACKAGE}.main"')
    content = content.replace('android:label="@string/app_name"', 'android:label="RezkaTV A Fork"')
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
    run(str(build_tools / "apksigner"), "verify", "--verbose", str(OUTPUT))
    print(OUTPUT)


if __name__ == "__main__":
    main()
