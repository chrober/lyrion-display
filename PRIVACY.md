# Lyrion Display — Privacy notice

This notice describes the Android application, maintained by the [chrober/lyrion-display project](https://github.com/chrober/lyrion-display). The app is an unofficial, free and open-source Lyrion companion. It does not require an account, and the app itself does not include advertising, analytics or remote crash-reporting SDKs.

## Local playback display and settings

Lyrion Display connects to the Lyrion Music Server you choose, and displays its Material Skin Now Playing interface. Network discovery takes place on the local network. Your chosen server and player, display settings, font choices and optional font-access permission are stored in the application's private storage. The app does not upload those settings or your music library to the maintainer. The server and Material Skin can have their own network activity, such as fetching artwork; their configuration and privacy practices are separate from this app's font feature. HTTP connections to an HTTP-configured Lyrion server are not encrypted; use a trusted network or HTTPS where appropriate.

## Optional online fonts (v0.6.0 and later)

Online access is disabled by default, including when upgrading from a version that did not have this permission. In Settings → Manage online fonts…, you can explicitly enable it after reading the notice. This is a voluntary choice to use the online feature. You can use the app, its built-in fonts and already downloaded fonts without enabling it. Withdraw permission at any time using **Allow online font access** in the same dialog. Withdrawal blocks further font requests, invalidates the previous session and requests cancellation of active connections; it cannot undo data already transmitted. No online font requests are made on startup, during playback, or solely because an installed font is selected.

When enabled, the application makes direct HTTPS requests for:

| Recipient | Purpose |
| --- | --- |
| Fontsource (`api.fontsource.org`) | Catalogue and font metadata; cached locally with ETag validation, refreshed on demand |
| jsDelivr (`cdn.jsdelivr.net`), Fontsource's distribution CDN | Font file downloads, package metadata, licence files and optional preview files |

Each service receives the network IP address and technical information necessary to process requests, including request URLs, timestamps, requested font identifiers or versions and a generic app user agent. The catalogue ETag is sent on revalidation. Search and category filtering take place locally. Font requests do not include search queries, track titles, artists, albums, cover artwork, Lyrion server addresses, playback history, login credentials or app-generated device identifiers. No cookie values are sent by the font transport. There is no separate backend operated by the app maintainer for this feature.

Fontsource uses Cloudflare Workers for its API. The service providers and their infrastructure may process request information for delivery, security, diagnostics or statistics and may process data outside your country, including outside the EEA. The app does not control their logging, locations, retention or onward processing. Consult [Fontsource's API implementation](https://github.com/fontsource/fontsource/tree/main/api), [Cloudflare's privacy policy](https://www.cloudflare.com/privacypolicy/) and [jsDelivr's privacy policy](https://www.jsdelivr.com/terms/privacy-policy) for provider information. A dedicated Fontsource API privacy notice and its precise retention and transfer arrangements have not been independently established by this project.

The catalogue and cache metadata stay locally until replaced or application data are cleared. Preview downloads are off by default and the preference is remembered independently of online access, limited to visible rows when enabled, and stored in a separate bounded cache (128 files / 16 MiB); the operating system may clear that cache. Installed font files and their licences stay on the device until you remove them in the **Installed** tab or clear application data. Removing fonts is local-only. Withdrawal does not delete your installed fonts or local cache.

## Your choices and contact

You can withdraw online font permission, remove downloaded fonts, clear the app's cache or clear its application data using Android settings. Clearing application data also resets the app's other local settings. For questions about this notice or privacy rights, contact the maintainer through the [project repository](https://github.com/chrober/lyrion-display) and request a private contact channel if needed. Do not post personal data, server addresses or logs in public issues. Requests concerning records held by third-party providers can also be directed to the relevant provider. Depending on applicable law, rights may include access, correction, erasure, restriction, portability, objection, withdrawal of consent and a complaint to a competent data protection authority. Withdrawal does not affect processing that occurred before withdrawal.

Opening this public notice or the linked provider policies in an external browser is a separate, user-initiated network action.
