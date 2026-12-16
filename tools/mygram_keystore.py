#!/usr/bin/env python3
"""Seal or open the MyGram signing keystore.

The APK signing key has to survive between CI runs: a key that changes makes the
phone uninstall before every update, which wipes the lock password and the
Passbox. It also must not be readable by anyone who can read this repository,
which is public.

So the keystore is kept sealed. The passphrase is a value that already lives in
the repository secrets (PUREGRAM_API_HASH); the key is derived from it with
PBKDF2-HMAC-SHA256 over a random salt, and the keystore is encrypted with
AES-256-GCM under a random IV. Only the salt, the IV and the ciphertext are
committed.

File layout:  b"MYGRAMKS1" + salt[16] + iv[12] + ciphertext + tag

Usage:
    mygram_keystore.py seal <passphrase> <keystore> <sealed-file>
    mygram_keystore.py open <passphrase> <sealed-file> <keystore>
"""
import hashlib
import os
import sys

MAGIC = b"MYGRAMKS1"
ITERATIONS = 600000
AAD = b"mygram-signing-keystore-v1"
SALT_LEN = 16
IV_LEN = 12


def derive(passphrase, salt):
    return hashlib.pbkdf2_hmac("sha256", passphrase.encode("utf-8"), salt, ITERATIONS, dklen=32)


def _aesgcm(key):
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    except ImportError:
        sys.exit("the python 'cryptography' package is needed: pip3 install cryptography")
    return AESGCM(key)


def seal(passphrase, src, dst):
    salt = os.urandom(SALT_LEN)
    iv = os.urandom(IV_LEN)
    with open(src, "rb") as f:
        plaintext = f.read()
    ciphertext = _aesgcm(derive(passphrase, salt)).encrypt(iv, plaintext, AAD)
    with open(dst, "wb") as f:
        f.write(MAGIC + salt + iv + ciphertext)
    print("sealed %d bytes into %s" % (len(plaintext), dst))


def open_sealed(passphrase, src, dst):
    with open(src, "rb") as f:
        blob = f.read()
    if not blob.startswith(MAGIC):
        sys.exit("%s is not a MyGram sealed keystore" % src)
    body = blob[len(MAGIC):]
    salt, iv, ciphertext = body[:SALT_LEN], body[SALT_LEN:SALT_LEN + IV_LEN], body[SALT_LEN + IV_LEN:]
    plaintext = _aesgcm(derive(passphrase, salt)).decrypt(iv, ciphertext, AAD)
    with open(dst, "wb") as f:
        f.write(plaintext)
    os.chmod(dst, 0o600)
    print("opened %d bytes into %s" % (len(plaintext), dst))


if __name__ == "__main__":
    if len(sys.argv) != 5 or sys.argv[1] not in ("seal", "open"):
        sys.exit(__doc__)
    action, passphrase, src, dst = sys.argv[1:5]
    if not passphrase:
        sys.exit("empty passphrase")
    if action == "seal":
        seal(passphrase, src, dst)
    else:
        open_sealed(passphrase, src, dst)
