#!/usr/bin/env python
"""Minimal Source RCON client (no deps) for the L4 harness.
   rcon.py <host> <port> <password> <command...>"""
import socket
import struct
import sys


def pkt(rid, ptype, body):
    data = struct.pack("<ii", rid, ptype) + body.encode("utf-8") + b"\x00\x00"
    return struct.pack("<i", len(data)) + data


def read_pkt(sock):
    raw = b""
    while len(raw) < 4:
        chunk = sock.recv(4 - len(raw))
        if not chunk:
            return None, None
        raw += chunk
    (length,) = struct.unpack("<i", raw)
    data = b""
    while len(data) < length:
        chunk = sock.recv(length - len(data))
        if not chunk:
            break
        data += chunk
    rid, ptype = struct.unpack("<ii", data[:8])
    return rid, data[8:-2].decode("utf-8", "replace")


def main():
    host, port, pw = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    cmd = " ".join(sys.argv[4:])
    sock = socket.create_connection((host, port), timeout=30)
    sock.sendall(pkt(1, 3, pw))
    rid, _ = read_pkt(sock)
    if rid == -1:
        print("RCON AUTH FAILED")
        sys.exit(2)
    sock.sendall(pkt(2, 2, cmd))
    rid, body = read_pkt(sock)
    print(body if body else "(empty response)")


if __name__ == "__main__":
    main()
