#!/usr/bin/env python3
"""Builds app/src/main/assets/blocklist.bin (gzipped, one domain per line) from StevenBlack/hosts.

Usage: tools/make_blocklist.py [path to a downloaded hosts file]
"""
import gzip
import pathlib
import re
import sys
import urllib.request

SOURCE = "https://raw.githubusercontent.com/StevenBlack/hosts/master/"
ASSETS = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets"

# Subscription and playback-rights services. Blocking them could unlock paid articles or stop videos playing.
KEEP_WORKING = {
    "cxense.com", "entitlements.jwplayer.com", "piano.io", "poool.fr", "subscribe.hearstmags.com", "tinypass.com",
}

# Listing one of these would break ordinary pages, so a bad upstream change stops the build instead.
MUST_NOT_BLOCK = {
    "akamaized.net", "amazonaws.com", "archive.org", "arxiv.org", "bbc.co.uk", "bbc.com", "bbci.co.uk", "cloudflare.com",
    "cloudfront.net", "fastly.net", "github.com", "google.com", "googleapis.com", "googlevideo.com", "gstatic.com",
    "guim.co.uk", "jsdelivr.net", "medium.com", "substack.com", "techcrunch.com", "theguardian.com", "theverge.com",
    "vimeo.com", "wordpress.com", "wp.com", "youtube-nocookie.com", "youtube.com", "ytimg.com",
}


def parents(domain):
    """The domain itself, then each parent, leaving out the top-level domain."""
    labels = domain.split(".")
    return [".".join(labels[i:]) for i in range(len(labels) - 1)]


def fetch(name):
    with urllib.request.urlopen(SOURCE + name) as response:
        return response.read().decode()


def main():
    hosts = pathlib.Path(sys.argv[1]).read_text() if len(sys.argv) > 1 else fetch("hosts")
    listed = set(re.findall(r"^0\.0\.0\.0\s+([a-z0-9_-]+(?:\.[a-z0-9_-]+)*\.[a-z][a-z0-9-]+)\s*(?:#.*)?$", hosts.lower(), re.M))
    listed = {d for d in listed if not KEEP_WORKING.intersection(parents(d))}
    if bad := {b for ok in MUST_NOT_BLOCK for b in parents(ok) if b in listed}:
        sys.exit(f"The list would block ordinary sites: {sorted(bad)}")
    domains = sorted(d for d in listed if not listed.intersection(parents(d)[1:]))

    # Not named .gz: Android's packaging would unzip it and drop the extension.
    out = ASSETS / "blocklist.bin"
    out.write_bytes(gzip.compress("\n".join(domains).encode(), 9, mtime=0))
    print(f"{len(listed)} domains, {len(domains)} after dropping covered subdomains, {out.stat().st_size} bytes")


if __name__ == "__main__":
    main()
