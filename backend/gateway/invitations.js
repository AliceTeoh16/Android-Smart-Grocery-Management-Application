const signingFingerprint = '69:D8:A5:27:81:73:58:F8:38:2D:51:69:D9:D8:D4:38:A7:60:31:B8:45:EE:80:8A:86:FE:41:0D:35:7B:AD:2C';

const association = [{
  relation: ['delegate_permission/common.handle_all_urls'],
  target: {
    namespace: 'android_app',
    package_name: 'com.xmum.smartgrocery',
    sha256_cert_fingerprints: [signingFingerprint]
  }
}];

export function serveInvitation(request, response, url) {
  if (!['GET', 'HEAD'].includes(request.method)) return false;
  if (url.pathname === '/.well-known/assetlinks.json') {
    response.writeHead(200, { 'content-type': 'application/json' });
    response.end(request.method === 'HEAD' ? undefined : JSON.stringify(association));
    return true;
  }
  if (url.pathname !== '/household/join') return false;

  const code = url.searchParams.get('code');
  const valid = code?.length === 6 && /^[0-9]{6}$/.test(code);
  response.writeHead(valid ? 200 : 400, {
    'content-type': 'text/html; charset=utf-8',
    'cache-control': 'no-store',
    'referrer-policy': 'no-referrer',
    'x-content-type-options': 'nosniff'
  });
  const title = valid ? 'Join a ShelfWise household' : 'Invalid ShelfWise invitation';
  const content = valid
    ? `<p>Household code <strong>${code}</strong></p>
      <a href="smartgrocery://household/join?code=${code}">Open ShelfWise</a>
      <p>With ShelfWise installed, sign in and use Join household to enter the code.</p>`
    : '<p>Ask the household owner for a new invitation.</p>';
  response.end(request.method === 'HEAD' ? undefined : `<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${title}</title>
<style>
  body { background: #f9f7f0; color: #263a2d; font: 1rem system-ui, sans-serif; margin: 0; }
  main { max-width: 30rem; margin: 12vh auto; padding: 1.5rem; }
  a { display: inline-block; background: #2e583e; color: white; padding: .85rem 1.25rem; border-radius: .8rem; }
</style>
<main><h1>${title}</h1>${content}</main></html>`);
  return true;
}
