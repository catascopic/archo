"""
Playing a game on this machine, with the Python client of the dominion_client package: what starts
the Kotlin server for it. It works only from the source tree, beside the Kotlin project it builds
and runs, so it is a package of its own, which make_package.py leaves out of the client's download;
dominion_client doesn't use it.

	local        a game against a bot (play, in console.bat's console): builds and starts the
	             server, and stops it after
	host         a game for several people, hosted on this machine (host, in that console), with
	             local's code; the others join with the client (join)
"""
