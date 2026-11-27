# Getting and installing YouTube cookies.txt

Cookies are optional. The plugin tries guest access first. This guide explains how
the **server owner** can export a YouTube session when the importer needs authentication.
Players do not need to provide cookies.

Treat the export like a login credential: keep it private, and upload it only to
your own server. Anyone who can read it may gain access to the exported session.
Do not share it in chat, screenshots, support tickets, public downloads, or Git.

## 1. Install a cookie exporter on your own computer

Choose the extension for your browser:

| Browser | Extension |
| --- | --- |
| Chrome | [Get cookies.txt LOCALLY, by kairi003](https://chromewebstore.google.com/detail/get-cookiestxt-locally/cclelndahbckbenkjhflpdbgdldlbecc) |
| Firefox | [cookies.txt, by Lennon Hill](https://addons.mozilla.org/en-US/firefox/addon/cookies-txt/) |

These are the exporter links in yt-dlp's official FAQ. Check the exact name and
developer before installing. The old Chrome extension named **Get cookies.txt**
without **LOCALLY** is a different extension that yt-dlp warns against.

You do not need Python, a terminal, or yt-dlp installed on your own computer for
this browser-export method.

## 2. Allow the exporter in a private window

1. Open your browser's extensions/add-ons management page.
2. Open the exporter's details or settings.
3. Enable **Allow in incognito** in Chrome, or permission to **Run in Private
   Windows** in Firefox.

Without this permission, the exporter may be unavailable in the next step.

## 3. Open a separate YouTube session

1. Close any existing private/incognito windows so you start with a fresh private
   session.
2. Open a new **Incognito window** in Chrome (`Ctrl+Shift+N`) or **Private Window**
   in Firefox (`Ctrl+Shift+P`).
3. Open [YouTube](https://www.youtube.com/) there and sign in to the account you
   intend to use for server imports. Enter credentials only on Google's own
   sign-in page; no extension or plugin needs your password.
4. In that **same tab**, open [https://www.youtube.com/robots.txt](https://www.youtube.com/robots.txt).
   A page of plain text is expected. Keep it as the only tab in this private session.

This follows yt-dlp's YouTube-specific export procedure. YouTube can rotate cookies
while a session remains open, so the next step ends that private session after export.

## 4. Export YouTube cookies in Netscape format

1. While the `youtube.com/robots.txt` tab is active, open the exporter's toolbar
   icon. If it is hidden, look in your browser's extensions menu.
2. Choose the **current site/domain** (`youtube.com`), rather than an export of all
   websites. Include YouTube's domain cookies, not just a single selected cookie.
3. If the exporter offers a format choice, select **Netscape** / **cookies.txt**,
   not JSON. Button names can vary between exporter versions.
4. Save/download the export, then rename the downloaded file to exactly:

   ```text
   cookies.txt
   ```

5. Close the entire private/incognito window after exporting. Do not reopen that
   private session or keep it running in another private window.
6. Open the downloaded file locally in a plain-text editor such as Notepad. Its
   first line must be one of:

   ```text
   # Netscape HTTP Cookie File
   ```

   ```text
   # HTTP Cookie File
   ```

   Below the header, expect tab-separated cookie rows with domains such as
   `.youtube.com` or `www.youtube.com`. Do not manually rewrite the rows or paste
   their contents anywhere.

On Windows, turn on **File name extensions** in File Explorer to confirm the name
is `cookies.txt`, not `cookies.txt.txt`. A JSON export cannot become a Netscape
export merely by changing its filename; choose the correct format and export again.

## 5. Upload the file to your Minecraft server

1. Open your hosting panel's file manager, or connect through your usual SFTP tool.
2. Starting from the server folder containing `server.properties`, open:

   ```text
   plugins/URLCustomDiscs/
   ```

3. Upload `cookies.txt` directly into that folder. The final server path must be:

   ```text
   plugins/URLCustomDiscs/cookies.txt
   ```

4. Keep access limited to the server owner and the server process. On a Linux
   host where you manage file permissions, owner-only read/write (`600`) is
   appropriate when the owner is also the account running the server.

Do not put the file inside the plugin JAR, the datapack, the resource pack, RSPM's
mixer folder, or a public web directory. If the plugin data folder does not exist,
start the installed plugin once so it creates the folder.

## 6. Check the configuration

Open `plugins/URLCustomDiscs/config.yml` and check this existing section:

```yaml
youtube:
  cookies-file: auto
```

`auto` already is the default. Do not add a second `youtube:` section if one exists.

- If the setting already says `auto`, uploading or replacing `cookies.txt` takes
  effect on the **next import**. A server restart is not necessary for that file change.
- If you changed the configuration setting itself, restart the server to apply it.
- An empty string (`cookies-file: ''`) disables cookies, even if the file exists.
- A different relative filename resolves inside `plugins/URLCustomDiscs/`.

## 7. Try an import through the disc burner

1. In Minecraft, open a disc burner.
2. Open **My song slots**, choose an available slot, and confirm creation/editing.
3. Paste a normal, short YouTube video link into the private chat prompt.
4. During import, look for this progress message:

   ```text
   Reading YouTube using the server's cookie file.
   ```

That message confirms the importer selected the cookie file; it does **not** prove
that YouTube accepted the session. Successful completion confirms the import worked.
The current `/customdisc status` output does not display cookie-detection details.

If you already imported a song recently, wait for your configured create/edit
cooldown before trying another one. The default cooldown is ten minutes.

## If something goes wrong

From Workshop 3.0.1 onward, failed imports also write safe diagnostic summaries to
the server console. To enable stage and tool-version details, run this as an operator:

```text
/customdisc debug on
```

Try the import once more, then inspect the console lines starting with
`Import debug:`, `YouTube diagnostic:`, or `Song import failed:`. In a hosting-panel
console, enter the command without its leading `/` if the panel requires that.

The latest YouTube extraction also writes:

```text
plugins/URLCustomDiscs/diagnostics/last-youtube-import.json
```

This file records fixed error codes and warning labels; it does not contain raw
cookie values, headers, URLs, or subprocess output. You can share those diagnostic
lines/file when asking for help. **Do not send `cookies.txt`.** Turn detailed logging
off with `/customdisc debug off` when finished. The toggle takes effect immediately.

The importer requests audio explicitly during metadata lookup. If an authenticated
attempt fails to provide an audio format, it can retry once without cookies for
a public video. It preserves the cookie file and reports which attempt failed.

| Message or symptom | What to check |
| --- | --- |
| Import still uses guest access | Check the exact server folder and filename, and confirm `cookies-file: auto`. A file on your own PC is not available to a remotely hosted server until you upload it. |
| Cookie file is missing or unreadable | Check the configured path and whether the server process can read the file. |
| Netscape format error | Export again using Netscape/cookies.txt format. Do not upload JSON or manually copied browser developer-tools data. |
| No YouTube cookies found | Export from the private YouTube tab, with the exporter allowed in private browsing. |
| All cookies expired / cookies rejected | Repeat the private-session export and replace the server's file. |
| Cookie export exceeds 1 MiB | Export only YouTube cookies, rather than cookies for every website. |
| Bot challenge, HTTP 403, missing token, or extractor error | Enable `/customdisc debug on` and inspect the saved diagnostic labels. Cookies do not guarantee access. The cause may involve the hosting IP, YouTube's current requirements, or the downloader. Do not assume every failure means the cookie export is wrong. |

The plugin validates the export, filters unrelated domains, and passes a private
copy to yt-dlp for each import. It leaves the original export unchanged and does
not include it in player resource packs. To stop using cookies, set
`cookies-file: ''` and restart; remove the unused server file when appropriate.

## Official references

- [yt-dlp: Exporting YouTube cookies](https://github.com/yt-dlp/yt-dlp/wiki/Extractors#exporting-youtube-cookies)
- [yt-dlp: How do I pass cookies to yt-dlp?](https://github.com/yt-dlp/yt-dlp/wiki/FAQ#how-do-i-pass-cookies-to-yt-dlp)

yt-dlp cautions that authenticated downloading can expose an account to restrictions.
Use authentication only when needed and keep the server's import rate modest.
