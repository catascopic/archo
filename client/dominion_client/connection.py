"""The connection to the server."""

import json
import socket
from collections.abc import Callable


class ConnectionLost(Exception):
	"""The connection to the server ended."""


class Interrupted(Exception):
	"""Waiting for the server was stopped, as asked (by Ctrl+C): see Connection.receive."""


class Connection:
	"""
	A connection to the server: a line of JSON each way.

	It waits for the server in short slices rather than all at once: on Windows, Ctrl+C can't
	interrupt a read from a socket, so with no limit it would do nothing until the server sent
	something. (A file from socket.makefile can't be read again after a timeout, so the lines are
	split here.)
	"""

	SLICE = 0.5  # seconds

	def __init__(self, host: str, port: int):
		self.socket = socket.create_connection((host, port), timeout=10)
		self.socket.settimeout(self.SLICE)
		self.received = b""  # what has come but isn't a whole line yet

	def send(self, message: dict) -> None:
		try:
			self.socket.sendall((json.dumps(message) + "\n").encode("utf-8"))
		except OSError as e:
			raise ConnectionLost(str(e)) from e

	def receive(self, interrupted: Callable[[], bool] = lambda: False) -> dict:
		"""
		The next message. Between slices of waiting, it asks interrupted whether to stop, and if so
		raises Interrupted, keeping what has come for the next call.
		"""
		while b"\n" not in self.received:
			if interrupted():
				raise Interrupted()
			try:
				chunk = self.socket.recv(65536)
			except TimeoutError:
				continue  # nothing yet; a Ctrl+C gets its chance here
			except OSError as e:
				raise ConnectionLost(str(e)) from e
			if not chunk:
				raise ConnectionLost("The server closed the connection.")
			self.received += chunk
		line, _, self.received = self.received.partition(b"\n")
		return json.loads(line.decode("utf-8"))

	def close(self) -> None:
		try:
			self.socket.close()
		except OSError:
			pass
