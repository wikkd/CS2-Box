#!/usr/bin/env python3
"""Minimal Source RCON client for CS2-Box LiveCheck dev-platform control.

Standard library only.  Importable API::

    from rcon_client import RconError, RconClient, rcon_command, rcon_ready

CLI (same argument order as scripts/l4/rcon.py, with an optional timeout)::

    python scripts/livecheck/rcon_client.py 127.0.0.1 25576 csboxdev list
"""
from __future__ import annotations

import argparse
import socket
import struct
import sys
import time
from typing import Optional

SERVERDATA_RESPONSE_VALUE = 0
SERVERDATA_EXECCOMMAND = 2
SERVERDATA_AUTH_RESPONSE = 2
SERVERDATA_AUTH = 3

_AUTH_ID = 1
_COMMAND_ID = 2
_MAX_PACKET = 16 * 1024 * 1024


class RconError(RuntimeError):
    """RCON transport, authentication or protocol error."""


def encode_packet(req_id: int, ptype: int, body: str) -> bytes:
    """Encode one Source RCON packet (length-prefixed, two trailing NULs)."""
    payload = struct.pack('<ii', int(req_id), int(ptype)) + str(body).encode('utf-8') + b'\x00\x00'
    return struct.pack('<i', len(payload)) + payload


class RconClient:
    """One short-lived Source RCON connection (connect + auth in connect())."""

    def __init__(self, host: str = '127.0.0.1', port: int = 25576,
                 password: str = 'csboxdev', timeout: float = 20.0):
        self.host = str(host)
        self.port = int(port)
        self.password = str(password)
        self.timeout = float(timeout)
        self._sock: Optional[socket.socket] = None

    def __enter__(self) -> 'RconClient':
        if self._sock is None:
            self.connect()
        return self

    def __exit__(self, exc_type, exc, tb):
        self.close()
        return False

    def close(self) -> None:
        sock, self._sock = self._sock, None
        if sock is not None:
            try:
                sock.close()
            except OSError:
                pass

    def connect(self) -> 'RconClient':
        """Open the TCP connection and authenticate (raises RconError)."""
        if self._sock is not None:
            return self
        try:
            sock = socket.create_connection((self.host, self.port), timeout=self.timeout)
        except OSError as exc:
            raise RconError(f'RCON connect to {self.host}:{self.port} failed: {exc}') from exc
        self._sock = sock
        try:
            sock.settimeout(self.timeout)
            sock.sendall(encode_packet(_AUTH_ID, SERVERDATA_AUTH, self.password))
            deadline = time.monotonic() + self.timeout
            while True:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise socket.timeout('timed out waiting for RCON auth response')
                sock.settimeout(remaining)
                pkt = self._read_packet()
                if pkt is None:
                    raise RconError('RCON connection closed during authentication')
                rid, ptype, _body = pkt
                if rid == -1:
                    raise RconError('RCON authentication failed (check rcon.password)')
                if ptype == SERVERDATA_AUTH_RESPONSE:
                    return self
                # Some servers emit an empty RESPONSE_VALUE(0) before the auth reply; keep reading.
        except RconError:
            self.close()
            raise
        except (OSError, socket.timeout) as exc:
            self.close()
            raise RconError(f'RCON authentication with {self.host}:{self.port} failed: {exc}') from exc

    def _recv_exact(self, n: int) -> Optional[bytes]:
        if self._sock is None:
            raise RconError('not connected')
        chunks = []
        got = 0
        while got < n:
            try:
                chunk = self._sock.recv(n - got)
            except socket.timeout:
                raise
            except OSError as exc:
                raise RconError(f'RCON socket error: {exc}') from exc
            if not chunk:
                return None
            chunks.append(chunk)
            got += len(chunk)
        return b''.join(chunks)

    def _read_packet(self):
        if self._sock is None:
            raise RconError('not connected')
        raw_len = self._recv_exact(4)
        if raw_len is None:
            return None
        (length,) = struct.unpack('<i', raw_len)
        if length < 10 or length > _MAX_PACKET:
            raise RconError(f'invalid RCON packet length: {length}')
        data = self._recv_exact(length)
        if data is None or len(data) < 10:
            return None
        rid, ptype = struct.unpack('<ii', data[:8])
        body = data[8:-2]
        return rid, ptype, body.decode('utf-8', 'replace')

    def command(self, command: str):
        """Run one console command and return its text output ('' if none)."""
        if self._sock is None:
            self.connect()
        assert self._sock is not None
        line = str(command).strip()
        if not line:
            raise ValueError('RCON command must not be empty')
        sock = self._sock
        try:
            sock.settimeout(self.timeout)
            sock.sendall(encode_packet(_COMMAND_ID, SERVERDATA_EXECCOMMAND, line))
            deadline = time.monotonic() + self.timeout
            first = None
            while True:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise socket.timeout('timed out waiting for RCON response')
                sock.settimeout(remaining)
                pkt = self._read_packet()
                if pkt is None:
                    if first is None:
                        if line.split()[0].lower() in ('stop', 'end', 'quit'):
                            return ''
                        raise RconError('RCON connection closed before any response')
                    break
                rid, ptype, body = pkt
                if rid == -1:
                    raise RconError('RCON authentication failed')
                if ptype == SERVERDATA_RESPONSE_VALUE:
                    first = pkt
                    break
                # Ignore other packet types until the command response arrives.
            bodies = []
            if first is not None:
                bodies.append(first[2])
                # Long replies arrive as several response packets; an empty packet terminates.
                while True:
                    sock.settimeout(0.2)
                    try:
                        pkt = self._read_packet()
                    except (socket.timeout, RconError):
                        break
                    if pkt is None:
                        break
                    rid, ptype, body = pkt
                    if ptype != SERVERDATA_RESPONSE_VALUE:
                        break
                    if not body:
                        break
                    bodies.append(body)
            return ''.join(bodies)
        except RconError:
            raise
        except socket.timeout as exc:
            raise RconError(f'timed out waiting for RCON response to {line!r}') from exc
        except OSError as exc:
            raise RconError(f'RCON command {line!r} failed: {exc}') from exc


def rcon_command(host: str = '127.0.0.1', port: int = 25576,
                 password: str = 'csboxdev', command: str = '',
                 timeout: float = 20.0):
    """Open a connection, run one command, close the connection, return output."""
    with RconClient(host, port, password, timeout=timeout) as client:
        return client.command(command)


def rcon_ready(host: str = '127.0.0.1', port: int = 25576,
               password: str = 'csboxdev', timeout: float = 2.0) -> bool:
    """Return True when connect + authenticate succeeds within timeout."""
    try:
        with RconClient(host, port, password, timeout=timeout):
            return True
    except Exception:
        return False


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description='Minimal Source RCON client (CS2-Box LiveCheck)')
    ap.add_argument('host')
    ap.add_argument('port', type=int)
    ap.add_argument('password')
    ap.add_argument('command', nargs='+')
    ap.add_argument('--timeout', type=float, default=20.0)
    args = ap.parse_args(argv)
    try:
        out = rcon_command(args.host, args.port, args.password,
                           ' '.join(args.command), timeout=args.timeout)
    except RconError as exc:
        print(f'RCON ERROR: {exc}', file=sys.stderr)
        return 2
    if out:
        sys.stdout.write(out)
        if not out.endswith('\n'):
            sys.stdout.write('\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
