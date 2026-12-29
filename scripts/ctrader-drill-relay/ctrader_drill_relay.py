#!/usr/bin/env python3
"""Relay between Broker Service and cTrader for two drills (Story 0272).

Every message passes unchanged, except for ONE order after the start:
- refusal: the volume is lowered below the minimum of the market, and cTrader's own answer is passed on;
- lost-answer: the order is unchanged, but cTrader's answer is dropped and the connection is cut.

Standard library only. Nothing received is ever written, on screen or in a file.
"""

import argparse
import asyncio
import base64
import hashlib
import ipaddress
import json
import re
import secrets
import socket
import ssl
import struct
import sys
from contextlib import suppress
from datetime import datetime
from pathlib import Path

REFUSAL = "refus"
LOST_ANSWER = "reponse-perdue"

OFFICIAL_HOSTS = ("demo.ctraderapi.com", "live.ctraderapi.com")
OFFICIAL_PORT = 5036

NEW_ORDER = 2106
SYMBOL_DETAILS = 2117
EXECUTION_EVENT = 2126
REJECTED = (7, "7", "ORDER_REJECTED")

ANSWER_TIMEOUT_SECONDS = 12
CONNECT_TIMEOUT_SECONDS = 10
MAX_MESSAGE_BYTES = 32 * 1024 * 1024

TEXT, CLOSE, PING, PONG = 1, 8, 9, 10
WEBSOCKET_KEY_SUFFIX = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


class RelayError(Exception):
    """Stops one connection. Its text is safe to show."""


def say(text):
    print(f"{datetime.now():%H:%M:%S}  {text}", flush=True)


async def connect_to_ctrader(host):
    """Opens the encrypted connection. The certificate and the name are always checked."""
    if host not in OFFICIAL_HOSTS:
        raise RelayError("adresse cTrader non officielle")
    return await asyncio.open_connection(host, OFFICIAL_PORT, ssl=ssl.create_default_context())


class Peer:
    """One side of the relay, reading and writing WebSocket messages."""

    def __init__(self, reader, writer, *, masks):
        self.reader = reader
        self.writer = writer
        self.masks = masks

    async def receive(self):
        """Returns (kind, bytes). The parts of a split message are joined."""
        kind, parts, size = None, [], 0
        while True:
            first, second = await self.reader.readexactly(2)
            opcode, length = first & 0x0F, second & 0x7F
            if first & 0x70 or bool(second & 0x80) == self.masks:
                raise RelayError("message WebSocket non conforme")
            if length == 126:
                (length,) = struct.unpack("!H", await self.reader.readexactly(2))
            elif length == 127:
                (length,) = struct.unpack("!Q", await self.reader.readexactly(8))
            size += length
            if size > MAX_MESSAGE_BYTES:
                raise RelayError("message trop long")
            mask = await self.reader.readexactly(4) if second & 0x80 else None
            data = await self.reader.readexactly(length)
            if mask:
                data = apply_mask(data, mask)
            if opcode >= CLOSE:
                return opcode, data
            if (opcode == 0) == (kind is None):
                raise RelayError("message WebSocket non conforme")
            kind = kind or opcode
            parts.append(data)
            if first & 0x80:
                return kind, b"".join(parts)

    async def send(self, kind, data):
        flag = 0x80 if self.masks else 0
        header = bytes([0x80 | kind])
        if len(data) < 126:
            header += bytes([flag | len(data)])
        elif len(data) < 65536:
            header += bytes([flag | 126]) + struct.pack("!H", len(data))
        else:
            header += bytes([flag | 127]) + struct.pack("!Q", len(data))
        if self.masks:
            mask = secrets.token_bytes(4)
            header += mask
            data = apply_mask(data, mask)
        self.writer.write(header + data)
        await self.writer.drain()

    def cut(self):
        self.writer.transport.abort()


def apply_mask(data, mask):
    if not data:
        return data
    key = (mask * (len(data) // 4 + 1))[: len(data)]
    return (int.from_bytes(data) ^ int.from_bytes(key)).to_bytes(len(data))


class DrillRelay:
    def __init__(self, mode, *, connect=connect_to_ctrader, answer_timeout=ANSWER_TIMEOUT_SECONDS):
        if mode not in (REFUSAL, LOST_ANSWER):
            raise ValueError("unknown drill mode")
        self.mode = mode
        self.armed = True
        self._connect = connect
        self._answer_timeout = answer_timeout

    async def serve(self, host, port):
        return await asyncio.start_server(self._handle, host, port)

    async def _handle(self, reader, writer):
        upstream_writer = None
        try:
            key, target = await accept_request(reader)
            async with asyncio.timeout(CONNECT_TIMEOUT_SECONDS):
                upstream_reader, upstream_writer = await self._connect(target)
                await open_websocket(upstream_reader, upstream_writer, target)
            writer.write(
                "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                f"Sec-WebSocket-Accept: {accept_key(key)}\r\n\r\n".encode()
            )
            await writer.drain()
            await Connection(
                self,
                Peer(reader, writer, masks=False),
                Peer(upstream_reader, upstream_writer, masks=True),
            ).run(self._answer_timeout)
        except RelayError as error:
            say(f"Connexion fermée : {error}.")
        except (OSError, TimeoutError, asyncio.IncompleteReadError, asyncio.LimitOverrunError) as error:
            # Only the type: the text could hold data of the connection.
            say(f"Connexion fermée ({type(error).__name__}).")
        finally:
            for side in (writer, upstream_writer):
                if side is not None:
                    side.close()

    def take_order(self):
        """True for the first order after the start, and never again."""
        taken, self.armed = self.armed, False
        return taken


class Connection:
    def __init__(self, relay, client, ctrader):
        self.relay = relay
        self.client = client
        self.ctrader = ctrader
        self.minimum_volumes = {}
        self.awaited_id = None
        self.answer_seen = asyncio.Event()

    async def run(self, answer_timeout):
        self.answer_timeout = answer_timeout
        tasks = [
            asyncio.create_task(self._client_to_ctrader()),
            asyncio.create_task(self._ctrader_to_client()),
        ]
        try:
            done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            for task in done:
                task.result()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
            if self.awaited_id is not None and not self.answer_seen.is_set():
                say("ATTENTION : réponse de cTrader non reçue. Vérifiez la position directement dans cTrader.")

    async def _client_to_ctrader(self):
        while True:
            kind, data = await self.client.receive()
            if kind not in (TEXT, CLOSE, PING, PONG):
                raise RelayError("message non prévu de Broker Service")
            if kind == TEXT and self.relay.armed:
                message = parse(data)
                if message is None:
                    raise RelayError("message illisible, non transmis")
                if number(message.get("payloadType")) == NEW_ORDER and self.relay.take_order():
                    if self.relay.mode == LOST_ANSWER:
                        await self._send_and_lose_answer(message, data)
                        return
                    data = self._with_refused_volume(message)
                    say("Ordre intercepté : volume abaissé sous le minimum, puis transmis à cTrader.")
                    say("Essai terminé. Les messages suivants passent sans changement.")
            await self.ctrader.send(kind, data)
            if kind == CLOSE:
                return

    async def _ctrader_to_client(self):
        while True:
            kind, data = await self.ctrader.receive()
            if self.awaited_id is not None:
                if kind == PING:
                    await self.ctrader.send(PONG, data)
                elif kind == CLOSE:
                    return
                elif kind == TEXT:
                    self._look_for_answer(data)
                continue
            if kind == TEXT and self.relay.armed:
                self._remember_minimum_volumes(data)
            await self.client.send(kind, data)
            if kind == CLOSE:
                return

    async def _send_and_lose_answer(self, message, data):
        order_id = message.get("clientMsgId")
        if not isinstance(order_id, str) or not order_id:
            raise RelayError("ordre sans identifiant de message, NON transmis à cTrader")
        self.awaited_id = order_id
        say("Ordre intercepté : transmis à cTrader sans changement. Sa réponse ne sera pas transmise.")
        await self.ctrader.send(TEXT, data)
        with suppress(TimeoutError):
            await asyncio.wait_for(self.answer_seen.wait(), self.answer_timeout)
        self.client.cut()
        self.ctrader.cut()
        say("Connexion coupée. Essai terminé. Les connexions suivantes passent sans changement.")

    def _look_for_answer(self, data):
        message = parse(data)
        if message is None or message.get("clientMsgId") != self.awaited_id or self.answer_seen.is_set():
            return
        self.answer_seen.set()
        payload = message.get("payload")
        code = payload.get("errorCode") if isinstance(payload, dict) else None
        rejected = isinstance(payload, dict) and payload.get("executionType") in REJECTED
        if code or rejected or number(message.get("payloadType")) != EXECUTION_EVENT:
            say(f"cTrader a REFUSÉ l'ordre ({safe_code(code)}). Réponse retenue. Aucune position n'est attendue.")
        else:
            say("cTrader a répondu à l'ordre. Réponse retenue. Une position réelle est probablement ouverte.")

    def _remember_minimum_volumes(self, data):
        message = parse(data)
        if message is None or number(message.get("payloadType")) != SYMBOL_DETAILS:
            return
        payload = message.get("payload")
        symbols = payload.get("symbol") if isinstance(payload, dict) else None
        for symbol in symbols if isinstance(symbols, list) else [symbols]:
            if isinstance(symbol, dict):
                symbol_id, minimum = number(symbol.get("symbolId")), number(symbol.get("minVolume"))
                if symbol_id is not None and minimum is not None:
                    self.minimum_volumes[symbol_id] = minimum

    def _with_refused_volume(self, message):
        payload = message.get("payload")
        if not isinstance(payload, dict):
            raise RelayError("ordre illisible, NON transmis à cTrader")
        minimum = self.minimum_volumes.get(number(payload.get("symbolId")))
        volume = number(payload.get("volume"))
        if minimum is None or minimum < 2 or volume is None:
            raise RelayError("volume minimum inconnu, ordre NON transmis à cTrader")
        lowered = minimum // 2
        if lowered >= volume:
            raise RelayError("volume de l'ordre déjà sous le minimum, ordre NON transmis à cTrader")
        payload["volume"] = lowered
        return json.dumps(message, separators=(",", ":")).encode()


def parse(data):
    try:
        message = json.loads(data)
    except ValueError:
        return None
    return message if isinstance(message, dict) else None


def number(value):
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value
    return int(value) if isinstance(value, str) and re.fullmatch(r"[0-9]{1,18}", value) else None


def safe_code(code):
    return code if isinstance(code, str) and re.fullmatch(r"[A-Z_]{1,64}", code) else "code non affiché"


def accept_key(key):
    return base64.b64encode(hashlib.sha1((key + WEBSOCKET_KEY_SUFFIX).encode()).digest()).decode()


async def read_head(reader):
    async with asyncio.timeout(CONNECT_TIMEOUT_SECONDS):
        lines = (await reader.readuntil(b"\r\n\r\n")).decode("latin-1").split("\r\n")
    headers = {}
    for line in lines[1:]:
        name, _, value = line.partition(":")
        headers[name.strip().lower()] = value.strip()
    return lines[0], headers


async def accept_request(reader):
    """The path names the official address, as the environment check of Broker Service requires."""
    request, headers = await read_head(reader)
    words = request.split(" ")
    target = words[1].strip("/") if len(words) == 3 and words[0] == "GET" else ""
    if target not in OFFICIAL_HOSTS:
        raise RelayError("l'adresse demandée ne se termine pas par un nom officiel de cTrader")
    if headers.get("upgrade", "").lower() != "websocket" or not headers.get("sec-websocket-key"):
        raise RelayError("la demande n'est pas une connexion WebSocket")
    return headers["sec-websocket-key"], target


async def open_websocket(reader, writer, host):
    key = base64.b64encode(secrets.token_bytes(16)).decode()
    writer.write(
        f"GET / HTTP/1.1\r\nHost: {host}:{OFFICIAL_PORT}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
        f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n".encode()
    )
    await writer.drain()
    status, headers = await read_head(reader)
    if " 101 " not in status + " " or headers.get("sec-websocket-accept") != accept_key(key):
        raise RelayError("cTrader n'a pas accepté la connexion")


def listening_address(name, *, in_container):
    """Loopback, or the container's own private address. Never every address of the computer."""
    try:
        address = ipaddress.ip_address(socket.gethostbyname(name))
    except OSError:
        raise ValueError("adresse d'écoute inconnue") from None
    if address.is_loopback:
        return str(address)
    if in_container and address.is_private and not (address.is_unspecified or address.is_link_local):
        return str(address)
    raise ValueError("le relais n'écoute que sur cet ordinateur ou sur le réseau privé des conteneurs")


async def main_async(mode, host, port):
    relay = DrillRelay(mode)
    server = await relay.serve(host, port)
    say(f"Relais prêt sur le port {port}. Essai choisi : {mode}. Il s'appliquera au prochain ordre seulement.")
    async with server:
        await server.serve_forever()


def main(arguments=None):
    parser = argparse.ArgumentParser(description="Relais pour les deux essais cTrader. Voir README.md.")
    parser.add_argument("--essai", required=True, choices=(REFUSAL, LOST_ANSWER))
    parser.add_argument("--ecoute", default="127.0.0.1", help="nom ou adresse privée où écouter")
    parser.add_argument("--port", type=int, default=OFFICIAL_PORT)
    options = parser.parse_args(arguments)
    try:
        host = listening_address(options.ecoute, in_container=Path("/.dockerenv").exists())
    except ValueError as error:
        parser.error(str(error))
    with suppress(KeyboardInterrupt):
        asyncio.run(main_async(options.essai, host, options.port))


if __name__ == "__main__":
    sys.exit(main())
