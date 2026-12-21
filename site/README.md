# The site

The page players download the client from, served from a Windows server of its own (not the game
server's), behind a Cloudflare Tunnel:

- `index.html`: the page: installing Python, unzipping, playing. `publish.py` fills in the download.
- `publish.py`: publishes the latest release: run every few minutes by Task Scheduler.
- `app.py`: serves what `publish.py` published, with Flask and Waitress.
- `tests/`: `python -m unittest` in this folder. The app's tests need Flask and Waitress, and are
  skipped without them.

## Releasing

A release is a tag whose name starts with `client-`. Make one when the game server you deploy speaks
the client's protocol, so the download never gets ahead of it. On your own machine, with everything
committed, on master:

```powershell
.\release.bat
```

It checks that nothing is left uncommitted and that the server and the client speak the same protocol, picks the
tag (`client-44` for protocol 44's first release, then `client-44.1`, `client-44.2`, ...), and asks before it pushes
master (if GitHub doesn't have the commit yet) and the tag. `release.bat --dry-run` only says what it would do. By
hand, it's an annotated tag (`-a`, so it has a date of its own, which is how `publish.py` tells the newest), pushed:

```powershell
git tag -a client-44 -m "Client release client-44"
```

```powershell
git push origin client-44
```

Within a few minutes the site publishes it. The download is named by its version
(`ArchoDominion-client-43-1a2b3c4.zip`), so Cloudflare never serves an old one under the new name, and
`latest.json` says which one is current, for the client's `-U`.

## Setting it up on the server

It needs Git and Python 3.12 or later on the path. In these steps the clone is `C:\dominion-repo`, the
folder served is `C:\dominion-site`, and the site is `https://dominion.example.com`: put your own.

1. Clone only the client and the site (no server code):

   ```powershell
   git clone --filter=blob:none --sparse https://github.com/catascopic/archo.git C:\dominion-repo
   ```

   ```powershell
   git -C C:\dominion-repo sparse-checkout set client site
   ```

2. Install Flask and Waitress, for the app:

   ```powershell
   py -m pip install flask waitress
   ```

3. Publish once by hand, to check it works (it needs a `client-` tag pushed first):

   ```powershell
   py C:\dominion-repo\site\publish.py --out C:\dominion-site --site https://dominion.example.com --server example.com:1869
   ```

   `--server` is the game server the client joins when the player's settings name none; leave it out
   to have the client ask.

4. Have Task Scheduler publish every 5 minutes. As one command (from an administrator's PowerShell, so
   it runs whether or not anyone is signed in), with what each run says added to a log outside the
   folder served:

   ```powershell
   schtasks /Create /TN "Dominion site" /SC MINUTE /MO 5 /RU SYSTEM /TR "cmd /c py C:\dominion-repo\site\publish.py --out C:\dominion-site --site https://dominion.example.com --server example.com:1869 >> C:\dominion-publish.log 2>&1"
   ```

   It runs as SYSTEM, so `py` and `git` have to be on the path for every user (the python.org
   installer's launcher and Git for Windows put them there). Each run fetches, and does nothing
   unless there's a newer `client-` tag. It checks the tag out, so the next run is that release's
   own `publish.py`.

5. Run the app the way you run your other Waitress apps. It listens on this machine only, where the
   tunnel connects:

   ```powershell
   py C:\dominion-repo\site\app.py --folder C:\dominion-site --port 8190
   ```

   A change to `app.py` takes effect when it's started again.

6. Add the hostname to the tunnel. With a tunnel run from a config file, add a rule above the last
   one in its `ingress` list:

   ```yaml
   - hostname: dominion.example.com
     service: http://localhost:8190
   ```

   then add the DNS record and restart `cloudflared`:

   ```powershell
   cloudflared tunnel route dns <tunnel name> dominion.example.com
   ```

   With a tunnel managed from the Cloudflare dashboard, add a public hostname to it there instead,
   with the service `http://localhost:8190`.
