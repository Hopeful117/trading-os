"""Run: python3 -m unittest discover -s scripts/ctrader-drill-relay"""

import asyncio
import base64
import contextlib
import io
import json
import unittest
from unittest import mock

import ctrader_drill_relay as drill
from ctrader_drill_relay import LOST_ANSWER, REFUSAL, TEXT, Peer

HOST = "demo.ctraderapi.com"
ACCOUNT = 987654321
SECRET = "very-secret-token"


def message(kind, message_id="m", **payload):
    return json.dumps({"clientMsgId": message_id, "payloadType": kind, "payload": payload}).encode()


def order(volume=100000, message_id="order-1"):
    # Unusual spacing on purpose: an unchanged order must keep every byte.
    return (
        f'{{ "clientMsgId":"{message_id}",  "payloadType":2106, "payload":{{"ctidTraderAccountId":{ACCOUNT},'
        f'"symbolId":7,"volume":{volume},"relativeStopLoss":300,"clientOrderId":"c-1"}} }}'
    ).encode()


class FakeCTrader:
    """Plain local server. It records the messages and gives the prepared answers."""

    def __init__(self):
        self.received = []
        self.connections = 0
        self.symbol = {"symbolId": 7, "minVolume": 100000}
        self.answer = message(2126, "order-1", executionType=3, order={"orderId": 555})
        self.drop_on_order = False

    async def start(self):
        self.server = await asyncio.start_server(self._serve, "127.0.0.1", 0)
        self.port = self.server.sockets[0].getsockname()[1]

    async def connect(self, host):
        assert host == HOST
        return await asyncio.open_connection("127.0.0.1", self.port)

    async def _serve(self, reader, writer):
        self.connections += 1
        _, headers = await drill.read_head(reader)
        writer.write(
            "HTTP/1.1 101 Switching Protocols\r\n"
            f"Sec-WebSocket-Accept: {drill.accept_key(headers['sec-websocket-key'])}\r\n\r\n".encode()
        )
        peer = Peer(reader, writer, masks=False)
        with contextlib.suppress(asyncio.IncompleteReadError, OSError):
            while True:
                kind, data = await peer.receive()
                if kind != TEXT:
                    return
                self.received.append(data)
                kind = json.loads(data)["payloadType"]
                if kind == 2106:
                    if self.drop_on_order:
                        peer.cut()
                        return
                    if self.answer:
                        await peer.send(TEXT, self.answer)
                elif kind == 2116:
                    await peer.send(TEXT, message(2117, symbol=[self.symbol]))
                else:
                    await peer.send(TEXT, message(kind + 1))
        writer.close()

    @property
    def orders(self):
        return [data for data in self.received if json.loads(data)["payloadType"] == 2106]


class DrillRelayTest(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.output = io.StringIO()
        redirect = contextlib.redirect_stdout(self.output)
        redirect.__enter__()
        self.addCleanup(redirect.__exit__, None, None, None)
        self.ctrader = FakeCTrader()
        await self.ctrader.start()
        self.addCleanup(self.ctrader.server.close)

    async def start(self, mode, answer_timeout=2):
        self.relay = drill.DrillRelay(mode, connect=self.ctrader.connect, answer_timeout=answer_timeout)
        self.server = await self.relay.serve("127.0.0.1", 0)
        self.addCleanup(self.server.close)
        self.port = self.server.sockets[0].getsockname()[1]

    async def client(self, path=HOST):
        reader, writer = await asyncio.open_connection("127.0.0.1", self.port)
        self.addCleanup(writer.close)
        key = base64.b64encode(b"0123456789abcdef").decode()
        writer.write(f"GET /{path} HTTP/1.1\r\nUpgrade: websocket\r\nSec-WebSocket-Key: {key}\r\n\r\n".encode())
        status, headers = await drill.read_head(reader)
        self.assertIn("101", status)
        self.assertEqual(drill.accept_key(key), headers["sec-websocket-accept"])
        return Peer(reader, writer, masks=True)

    async def exchange(self, client, data):
        await client.send(TEXT, data)
        return (await asyncio.wait_for(client.receive(), 3))[1]

    async def assert_cut(self, client):
        with self.assertRaises((asyncio.IncompleteReadError, OSError)):
            await asyncio.wait_for(client.receive(), 3)

    async def test_refusal_lowers_one_order_and_returns_the_real_answer(self):
        await self.start(REFUSAL)
        self.ctrader.answer = message(2132, "order-1", errorCode="TRADING_BAD_VOLUME")
        client = await self.client()
        await self.exchange(client, message(2116))

        self.assertEqual(self.ctrader.answer, await self.exchange(client, order()))
        sent, original = json.loads(self.ctrader.orders[0]), json.loads(order())
        self.assertEqual(50000, sent["payload"].pop("volume"))
        original["payload"].pop("volume")
        self.assertEqual(original, sent)

        await self.exchange(client, order())
        self.assertEqual([order()], self.ctrader.orders[1:])

    async def test_refusal_does_not_send_an_order_without_a_known_minimum(self):
        for symbol in (None, {"symbolId": 8, "minVolume": 100000}, {"symbolId": 7}, {"symbolId": 7, "minVolume": 1}):
            with self.subTest(symbol=symbol):
                await self.start(REFUSAL)
                client = await self.client()
                if symbol:
                    self.ctrader.symbol = symbol
                    await self.exchange(client, message(2116))
                await client.send(TEXT, order())
                await self.assert_cut(client)
                self.assertEqual([], self.ctrader.orders)
        self.assertIn("NON transmis", self.output.getvalue())

    async def test_refusal_never_raises_the_volume(self):
        await self.start(REFUSAL)
        client = await self.client()
        await self.exchange(client, message(2116))
        await client.send(TEXT, order(volume=40000))
        await self.assert_cut(client)
        self.assertEqual([], self.ctrader.orders)

    async def test_lost_answer_sends_the_identical_order_once_then_cuts(self):
        await self.start(LOST_ANSWER)
        client = await self.client()
        await self.exchange(client, message(2100))
        await client.send(TEXT, order())
        await self.assert_cut(client)
        self.assertEqual([order()], self.ctrader.orders)
        self.assertIn("Une position réelle est probablement ouverte", self.output.getvalue())

        again = await self.client()
        self.assertEqual(self.ctrader.answer, await self.exchange(again, order()))

    async def test_lost_answer_says_when_ctrader_refused(self):
        for answer in (
            message(2132, "order-1", errorCode="MARKET_CLOSED"),
            message(2126, "order-1", executionType=7),
        ):
            with self.subTest(answer=answer):
                await self.start(LOST_ANSWER)
                self.ctrader.answer = answer
                client = await self.client()
                await client.send(TEXT, order())
                await self.assert_cut(client)
        self.assertEqual(2, self.output.getvalue().count("a REFUSÉ l'ordre"))
        self.assertIn("MARKET_CLOSED", self.output.getvalue())

    async def test_lost_answer_warns_when_no_answer_was_seen(self):
        for silent in (True, False):
            with self.subTest(silent=silent):
                await self.start(LOST_ANSWER, answer_timeout=0.2)
                self.ctrader.answer, self.ctrader.drop_on_order = None, not silent
                client = await self.client()
                await client.send(TEXT, order())
                await self.assert_cut(client)
                await asyncio.sleep(0.05)
        self.assertEqual(2, self.output.getvalue().count("réponse de cTrader non reçue"))
        self.assertEqual(2, len(self.ctrader.orders))

    async def test_other_messages_pass_unchanged_whatever_their_size(self):
        for mode in (REFUSAL, LOST_ANSWER):
            await self.start(mode)
            client = await self.client()
            for size in (0, 200, 70000):
                data = message(2133, text="é" * size)
                self.assertEqual(message(2134), await self.exchange(client, data))
                self.assertEqual(data, self.ctrader.received[-1])
            self.assertTrue(self.relay.armed)

    async def test_an_early_disconnection_does_not_use_the_drill(self):
        await self.start(LOST_ANSWER)
        client = await self.client()
        await self.exchange(client, message(2100))
        client.cut()
        await asyncio.sleep(0.05)
        self.assertTrue(self.relay.armed)

        client = await self.client()
        await client.send(TEXT, order())
        await self.assert_cut(client)
        self.assertEqual(1, len(self.ctrader.orders))

    async def test_an_unofficial_address_is_refused_before_any_connection(self):
        await self.start(REFUSAL)
        for path in ("", "example.com", f"{HOST}.example.com"):
            reader, writer = await asyncio.open_connection("127.0.0.1", self.port)
            writer.write(f"GET /{path} HTTP/1.1\r\nUpgrade: websocket\r\nSec-WebSocket-Key: a\r\n\r\n".encode())
            self.assertEqual(b"", await reader.read())
            writer.close()
        self.assertEqual(0, self.ctrader.connections)
        with self.assertRaises(drill.RelayError):
            await drill.connect_to_ctrader("example.com")

    async def test_the_official_connection_is_encrypted_and_checked(self):
        with mock.patch.object(asyncio, "open_connection", mock.AsyncMock(return_value=(None, None))) as opened:
            await drill.connect_to_ctrader(HOST)
        self.assertEqual((HOST, 5036), opened.call_args.args)
        context = opened.call_args.kwargs["ssl"]
        self.assertTrue(context.check_hostname)
        self.assertEqual(drill.ssl.CERT_REQUIRED, context.verify_mode)

    async def test_nothing_private_is_written(self):
        for mode in (REFUSAL, LOST_ANSWER):
            await self.start(mode)
            self.ctrader.answer = message(2132, "order-1", errorCode=f"{SECRET} {ACCOUNT}")
            broken = await self.client()
            await broken.send(TEXT, f"{SECRET} {ACCOUNT}".encode())
            await self.assert_cut(broken)
            client = await self.client()
            await self.exchange(client, message(2102, accessToken=SECRET, ctidTraderAccountId=ACCOUNT))
            await self.exchange(client, message(2116))
            await client.send(TEXT, order())
            with contextlib.suppress(asyncio.IncompleteReadError, OSError):
                await client.receive()
        self.assertNotIn(SECRET, self.output.getvalue())
        self.assertNotIn(str(ACCOUNT), self.output.getvalue())


class StartTest(unittest.TestCase):
    def test_the_mode_is_required(self):
        for arguments in ([], ["--essai", "autre"]):
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                drill.main(arguments)

    def test_it_listens_only_on_the_computer_or_the_container_network(self):
        self.assertEqual("127.0.0.1", drill.listening_address("127.0.0.1", in_container=False))
        self.assertEqual("172.18.0.5", drill.listening_address("172.18.0.5", in_container=True))
        for address, in_container in (
            ("0.0.0.0", True), ("0.0.0.0", False), ("192.168.1.10", False), ("8.8.8.8", True)):
            with self.subTest(address=address), self.assertRaises(ValueError):
                drill.listening_address(address, in_container=in_container)


if __name__ == "__main__":
    unittest.main()
