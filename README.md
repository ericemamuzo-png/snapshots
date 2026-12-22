# Snapshots

A general-purpose website screenshot capture service powered by Cloudflare Browser Run.

## Features

- Captures real rendered websites, including JavaScript-driven pages.
- PNG output with mobile and desktop viewport controls.
- Optional full-page capture.
- Authenticated endpoint; the capture token is stored as a Cloudflare Worker secret.
- Blocks localhost and common private-network IP address ranges.

## Endpoint

`GET /capture?url=https://example.com`

Optional query parameters:

- `width`: viewport width (default 390; range 320–2560)
- `height`: viewport height (default 844; range 320–4000)
- `scale`: device scale factor (default 2; range 1–3)
- `fullPage=true`: capture the full page

Send the secret in the request header:

`Authorization: Bearer YOUR_CAPTURE_TOKEN`

The response is a PNG image attachment.

## Local development

Install Wrangler, configure a Browser Run binding, and set the secret:

```sh
npx wrangler secret put CAPTURE_TOKEN
npx wrangler dev
```

## Security

Do not remove authentication or expose the capture endpoint without a token. The endpoint accepts public website URLs only and rejects local/private literal IP addresses. Use only with websites you are authorized to capture.
