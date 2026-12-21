"""
The site: serves the folder publish.py publishes to (the page, latest.json and the downloads), with Waitress,
behind the Cloudflare Tunnel. Nothing else: no page is made here.

	python site/app.py --folder C:\\dominion-site --port 8190

It listens on this machine only (127.0.0.1), where the tunnel connects. Needs Flask and Waitress
(pip install flask waitress).

How long Cloudflare and browsers may keep each file: latest.json, the page and its images not without asking
whether they changed, since a release may change them; a download for a year, since its name is its version and
it never changes.
"""

import argparse
import re
from pathlib import Path

from flask import Flask, abort, send_from_directory
from waitress import serve

ZIP_NAME = re.compile(r"ArchoDominion-[A-Za-z0-9._-]+\.zip")
IMAGE_NAME = re.compile(r"[A-Za-z0-9_-]+\.(png|jpg|gif|svg)")  # the page's
YEAR = 365 * 24 * 60 * 60


def create_app(folder: Path) -> Flask:
	app = Flask(__name__)

	@app.get("/")
	def page():
		return no_cache(send_from_directory(folder, "index.html"))

	@app.get("/latest.json")
	def latest():
		return no_cache(send_from_directory(folder, "latest.json"))

	@app.get("/<name>")
	def download(name: str):
		if IMAGE_NAME.fullmatch(name):
			return no_cache(send_from_directory(folder, name))
		if not ZIP_NAME.fullmatch(name):
			abort(404)
		response = send_from_directory(folder, name, max_age=YEAR)
		response.headers["Cache-Control"] = f"public, max-age={YEAR}, immutable"
		return response

	return app


def no_cache(response):
	"""Fetched fresh each time: a cache may keep it, but must ask first whether it changed."""
	response.headers["Cache-Control"] = "no-cache"
	return response


def main() -> None:
	parser = argparse.ArgumentParser(description="Serve the Dominion site.")
	parser.add_argument("--folder", type=Path, required=True, help="the folder publish.py publishes to (its --out)")
	parser.add_argument("--port", type=int, default=8190, help="the port the tunnel connects to (default: 8190)")
	args = parser.parse_args()
	serve(create_app(args.folder.resolve()), host="127.0.0.1", port=args.port)


if __name__ == "__main__":
	main()
