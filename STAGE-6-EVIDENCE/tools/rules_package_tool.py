#!/usr/bin/env python3
"""Stage 6: локальный инструмент подписи/проверки пакета правил.

Ключи создаются/хранятся ВНЕ репозитория (например, в /private/tmp/...).
Формат пакета совпадает с RulesPackageVerifier/RulesPackageCrypto:
  подпись SHA256withRSA над:
  "HDREZKA-RULES-PACKAGE-V1\n" + packageVersion + "\n" + точные байты rules.json
  (в JSON правила хранятся как hex точных байт, rulesSha256 — SHA-256 этих байт).
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile

FORMAT = "hdrezka-rules-package"
FORMAT_VERSION = 1
DOMAIN = "HDREZKA-RULES-PACKAGE-V1"
SHA_RE = re.compile(r'("remoteRules"\s*:\s*\{[^{}]*?"sha256"\s*:\s*)"[^"]*"')


def canonical_text(text):
    return SHA_RE.sub(lambda m: m.group(1) + '""', text)


def canonical_sha256(text):
    return hashlib.sha256(canonical_text(text).encode("utf-8")).hexdigest()


def with_self_pin(text):
    data = json.loads(text)
    remote = data.setdefault("remoteRules", {})
    remote["sha256"] = ""
    raw = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    pin = canonical_sha256(raw)
    remote["sha256"] = pin
    return json.dumps(data, ensure_ascii=False, indent=2) + "\n", pin


def signing_payload(version, rules_bytes):
    return (DOMAIN + "\n" + str(version) + "\n").encode("ascii") + rules_bytes


def run(cmd, **kw):
    return subprocess.run(cmd, check=True, **kw)


def cmd_keygen(args):
    os.makedirs(os.path.dirname(os.path.abspath(args.private_key)), exist_ok=True)
    run([
        "openssl", "genpkey", "-algorithm", "RSA",
        "-pkeyopt", "rsa_keygen_bits:2048",
        "-out", args.private_key,
    ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    os.chmod(args.private_key, 0o600)
    run(["openssl", "pkey", "-in", args.private_key, "-pubout", "-out", args.public_key],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    der = subprocess.check_output([
        "openssl", "pkey", "-pubin", "-in", args.public_key, "-outform", "DER",
    ])
    print(der.hex())


def cmd_self_pin(args):
    text = open(args.rules_in, encoding="utf-8").read()
    pinned, pin = with_self_pin(text)
    open(args.rules_out, "w", encoding="utf-8").write(pinned)
    print(pin)


def cmd_package(args):
    text = open(args.rules_json, encoding="utf-8").read()
    if args.url:
        data = json.loads(text)
        data["remoteRules"]["url"] = args.url
        text = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    pinned, _ = with_self_pin(text)
    rules_bytes = pinned.encode("utf-8")
    rules_sha = hashlib.sha256(rules_bytes).hexdigest()
    payload = signing_payload(args.version, rules_bytes)
    with tempfile.TemporaryDirectory() as td:
        payload_path = os.path.join(td, "payload.bin")
        sig_path = os.path.join(td, "sig.bin")
        open(payload_path, "wb").write(payload)
        run(["openssl", "dgst", "-sha256", "-sign", args.private_key,
             "-out", sig_path, payload_path])
        signature = open(sig_path, "rb").read().hex()
    envelope = {
        "format": FORMAT,
        "formatVersion": FORMAT_VERSION,
        "packageVersion": args.version,
        "rulesSha256": rules_sha,
        "rulesHex": rules_bytes.hex(),
        "signature": signature,
    }
    open(args.out, "w", encoding="utf-8").write(
        json.dumps(envelope, ensure_ascii=False, separators=(",", ":"))
    )
    print(f"version={args.version} rulesSha256={rules_sha} package={args.out}")


def cmd_verify(args):
    env = json.loads(open(args.package_json, encoding="utf-8").read())
    if env.get("format") != FORMAT or env.get("formatVersion") != FORMAT_VERSION:
        print("bad format", file=sys.stderr)
        return 2
    version = env.get("packageVersion")
    if not isinstance(version, int) or version <= 0:
        print("bad version", file=sys.stderr)
        return 2
    rules_bytes = bytes.fromhex(env["rulesHex"])
    rules_sha = hashlib.sha256(rules_bytes).hexdigest()
    if rules_sha != str(env.get("rulesSha256", "")).lower():
        print("bad hash", file=sys.stderr)
        return 3
    rules_text = rules_bytes.decode("utf-8")
    if canonical_sha256(rules_text) != json.loads(rules_text)["remoteRules"]["sha256"].lower():
        print("pin mismatch", file=sys.stderr)
        return 4
    payload = signing_payload(version, rules_bytes)
    with tempfile.TemporaryDirectory() as td:
        payload_path = os.path.join(td, "payload.bin")
        sig_path = os.path.join(td, "sig.bin")
        open(payload_path, "wb").write(payload)
        open(sig_path, "wb").write(bytes.fromhex(env["signature"]))
        proc = subprocess.run(
            ["openssl", "dgst", "-sha256", "-verify", args.public_key,
             "-signature", sig_path, payload_path],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )
        if proc.returncode != 0:
            print("bad signature", file=sys.stderr)
            return 5
    print(f"OK version={version} rulesSha256={rules_sha} rulesBytes={len(rules_bytes)}")
    return 0


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("keygen")
    p.add_argument("private_key")
    p.add_argument("public_key")
    p.set_defaults(func=cmd_keygen)
    p = sub.add_parser("self-pin")
    p.add_argument("rules_in")
    p.add_argument("rules_out")
    p.set_defaults(func=cmd_self_pin)
    p = sub.add_parser("package")
    p.add_argument("rules_json")
    p.add_argument("private_key")
    p.add_argument("version", type=int)
    p.add_argument("out")
    p.add_argument("--url", default=None)
    p.set_defaults(func=cmd_package)
    p = sub.add_parser("verify")
    p.add_argument("package_json")
    p.add_argument("public_key")
    p.set_defaults(func=cmd_verify)
    args = ap.parse_args()
    result = args.func(args)
    sys.exit(result if isinstance(result, int) else 0)


if __name__ == "__main__":
    main()
