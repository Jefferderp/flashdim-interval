"""Only invoke on disposable, detached Actions checkouts. No Gradle here."""
import hashlib
import json
import os
import re
import subprocess as sp
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.error import HTTPError
from urllib.request import Request, urlopen

FORK = 'Jefferderp/flashdim-interval'
UPSTREAM = 'cyb3rko/flashdim'
PROTECTED = ('.github/workflows', '.github/interval')
REPORT = '.github/release-audit.md'
APK = 'FlashDim-Interval.apk'
PACKAGE = 'com.cyb3rko.flashdim'
env = os.environ


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def api(path, missing_ok=False):
    request = Request('https://api.github.com/repos/' + path,
                      headers={'Authorization': 'Bearer ' + env['GH_TOKEN']})
    try:
        with urlopen(request, timeout=30) as response:
            return json.load(response)
    except HTTPError as error:
        if missing_ok and error.code == 404:
            return {}
        raise


def version_key(name):
    return tuple(map(int, name.split('.')))


def stable(data):
    return (data.get('draft') is False and data.get('prerelease') is False
            and bool(data.get('published_at'))
            and re.fullmatch(r'v(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}', data.get('tag_name') or '')
            and not re.search(r'alpha|beta|(?<![a-z])(?:rc|release[ _-]*candidate|pre(?:[ _-]*release)?|'
                              r'preview|nightly|snapshot|dev(?:elopment)?|canary|experimental|unstable)(?![a-z])',
                              data.get('name') or '', re.I))


def latest():
    # GitHub's /latest may point to a mislabeled preview or an older hotfix.
    page = 1
    tags = []
    while True:
        releases = api(f'{UPSTREAM}/releases?per_page=100&page={page}')
        require(isinstance(releases, list), 'Invalid upstream release response')
        tags.extend(item['tag_name'] for item in releases if stable(item))
        if len(releases) < 100:
            return max(tags, key=lambda tag: version_key(tag[1:]), default=None)
        page += 1


def git(*args):
    return sp.check_output(['git', *args], text=True).strip()


def version(ref):
    script = git('show', f'{ref}:app/build.gradle.kts')
    names = re.findall(r'(?m)^\s*versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"\s*$', script)
    codes = re.findall(r'(?m)^\s*versionCode\s*=\s*([1-9][0-9]*)\s*$', script)
    require(len(names) == len(codes) == 1, 'Review changed Android version declarations')
    return names[0], int(codes[0])


def check_main():
    require(api(f'{FORK}/git/ref/heads/main')['object']['sha'] == env['GITHUB_SHA'],
            'main advanced; run a fresh workflow')


def ancestor(base, tip):
    status = sp.run(['git', 'merge-base', '--is-ancestor', base, tip]).returncode
    require(status in (0, 1), 'Cannot determine ancestry')
    return status == 0


def merge(upstream, tag):
    if ancestor(upstream, 'HEAD'):
        return
    # Fixed inputs make the two independent merges produce identical commit IDs.
    when = max(int(git('show', '-s', '--format=%ct', rev)) for rev in ('HEAD', upstream)) + 1
    for role in ('AUTHOR', 'COMMITTER'):
        env[f'GIT_{role}_NAME'] = 'github-actions[bot]'
        env[f'GIT_{role}_EMAIL'] = '41898282+github-actions[bot]@users.noreply.github.com'
        env[f'GIT_{role}_DATE'] = f'@{when} +0000'
    result = sp.run(['git', 'merge', '--no-ff', '--no-commit', upstream], stdout=sp.PIPE)
    require(result.returncode in (0, 1) and git('rev-parse', 'MERGE_HEAD') == upstream,
            'Unexpected merge state')
    # Resolve modify/delete conflicts too, including upstream workflow deletions in this fork.
    protected = (*PROTECTED, REPORT) if git('ls-files', '--', REPORT) else PROTECTED
    git('add', '-A', '--', *protected)
    git('restore', '--source=HEAD', '--staged', '--worktree', '--', *protected)
    require(not git('ls-files', '-u'), 'Merge conflict outside fork automation; resolve manually')
    git('diff', '--exit-code', 'HEAD', '--', *PROTECTED, REPORT)
    git('commit', '-m', f'Merge {UPSTREAM} {tag}')


def published():
    data = api(f'{FORK}/releases/latest')
    tag = data['tag_name']
    require(data['published_at'] and not data['draft'] and not data['prerelease'] and
            re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+-interval\.[0-9a-f]{12}', tag),
            'Unexpected fork release')
    sha = git('rev-parse', f'refs/tags/{tag}^{{commit}}')
    git('merge-base', '--is-ancestor', sha, 'HEAD')
    name, code = version(sha)
    require(tag == f'v{name}-interval.{sha[:12]}', 'Release tag does not match source')
    return data, sha, name, code


def current(sha, upstream):
    # An audit changes HEAD, not the APK. Never hide an unbuilt upstream merge.
    if not ancestor(upstream, sha):
        return False
    excluded = [f':(exclude){p}' for p in (*PROTECTED, REPORT, 'README.md')]
    status = sp.run(['git', 'diff', '--quiet', sha, 'HEAD', '--', '.', *excluded]).returncode
    require(status in (0, 1), 'Cannot compare release source')
    return status == 0


def due():
    require(git('rev-parse', '--is-shallow-repository') == 'false', 'Need full audit history')
    last = git('log', '-1', '--format=%ct', '--', REPORT)
    return not last or int(time.time()) // 86400 - int(last) // 86400 >= 30


def evidence(data):
    # Bind the read-only job's result to the same release, assets and signer in the writer.
    assets = {a['name']: a['digest'] for a in data['assets'] if a['state'] == 'uploaded'}
    require(re.fullmatch('sha256:[0-9a-f]{64}', assets.get(APK) or ''), 'Missing APK or digest')
    digest = assets[APK].removeprefix('sha256:')
    cert = env['CERT_SHA256']
    require(re.fullmatch('[0-9a-f]{64}', cert), 'Invalid signing certificate pin')
    sums = f'{digest}  {APK}\n'.encode()
    require(assets.get('SHA256SUMS') == 'sha256:' + hashlib.sha256(sums).hexdigest(),
            'Release checksum metadata mismatch')
    return f"{data['id']}:{data['tag_name']}:{digest}:{cert}", digest, sums


def audit(data, name, code):
    if not due():
        print('Published APK audit not due yet')
        return
    result, digest, sums = evidence(data)
    sdk = Path(env['ANDROID_HOME']) / 'build-tools'
    tools = max((p for p in sdk.iterdir() if re.fullmatch(r'\d+\.\d+\.\d+', p.name)),
                key=lambda p: tuple(map(int, p.name.split('.'))))
    with TemporaryDirectory(dir=env['RUNNER_TEMP']) as directory:
        sp.run(['gh', 'release', 'download', data['tag_name'], '--repo', FORK,
                '--pattern', APK, '--pattern', 'SHA256SUMS'], cwd=directory, check=True)
        apk = Path(directory) / APK
        require(hashlib.sha256(apk.read_bytes()).hexdigest() == digest and
                apk.with_name('SHA256SUMS').read_bytes() == sums, 'APK checksum mismatch')
        certs = sp.check_output([tools / 'apksigner', 'verify', '--print-certs', apk], text=True)
        signers = re.findall(r'(?m)^(?:Signer #\d+|V[\d.]+ Signer):? certificate SHA-256 digest: (.+)$', certs)
        require(set(signers) == {env['CERT_SHA256']}, 'Unexpected APK signer')
        manifest = sp.check_output([tools / 'aapt2', 'dump', 'badging', apk], text=True)
        prefix = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{name}'"
        require(manifest.startswith(prefix) and 'application-debuggable' not in manifest,
                'Unexpected APK metadata')
    print(f'Verified {PACKAGE} {name} ({code}), SHA-256 {digest} and pinned APK signature')
    with open(env['GITHUB_OUTPUT'], 'a') as output:
        print(f'audit={result}', file=output)


def record():
    check_main()
    require(git('rev-parse', 'HEAD') == env['GITHUB_SHA'] and not git('status', '--porcelain'),
            'Unexpected report checkout')
    if not due():
        print('Report already current')
        return
    data, sha, name, code = published()
    result, digest, _ = evidence(data)
    require(result == env['VERIFIED_AUDIT'], 'Release or signer changed since verification')
    url = f'https://github.com/{FORK}'
    tag = data['tag_name']
    today = datetime.now(timezone.utc).date()
    require(not Path(REPORT).is_symlink(), 'Unexpected report symlink')
    Path(REPORT).write_text(f'''# FlashDim Interval APK integrity check

[Verified {today} UTC]({url}/actions/runs/{env['GITHUB_RUN_ID']}) · [{tag}]({url}/releases/tag/{tag})

- Release source: [{sha}]({url}/commit/{sha})
- `{APK}` matched `SHA256SUMS` and GitHub's SHA-256: `{digest}`
- APK signature verified against the pinned certificate (SHA-256): `{env['CERT_SHA256']}`
- Non-debuggable package and version matched source: `{PACKAGE}` {name} (versionCode {code})
''')
    git('add', '--', REPORT)
    git('-c', 'user.name=github-actions[bot]', '-c', 'user.email=41898282+github-actions[bot]@users.noreply.github.com',
        'commit', '-m', 'Record FlashDim Interval APK verification', '--', REPORT)
    git('-c', 'credential.helper=', '-c', 'credential.helper=!gh auth git-credential',
        'push', 'origin', 'HEAD:refs/heads/main')


def fetch_upstream(tag):
    git('fetch', '--no-tags', f'https://github.com/{UPSTREAM}.git', f'refs/tags/{tag}')
    return git('rev-parse', 'FETCH_HEAD^{commit}')


def prepare(reproduce):
    check_main()
    require(git('rev-parse', 'HEAD') == env['GITHUB_SHA'] and
            git('rev-parse', '--abbrev-ref', 'HEAD') == 'HEAD' and not git('status', '--porcelain'),
            'Need a clean detached event checkout')
    tag = latest()
    previous, old_code = version('HEAD')
    if not tag or version_key(tag[1:]) < version_key(previous):
        require(not reproduce, 'No eligible stable release to reproduce')
        print('No eligible stable upstream release; checking the published APK audit')
        data, _, released_name, released_code = published()
        audit(data, released_name, released_code)
        return
    print(f'Highest stable upstream release: {tag}')
    upstream = fetch_upstream(tag)
    name, code = version(upstream)
    require(tag == 'v' + name, 'Upstream tag/version mismatch')
    if (name, code) != (previous, old_code):
        require(version_key(name) > version_key(previous) and code > old_code,
                'Refusing version rollback or reused versionCode')
    merge(upstream, tag)
    require(version('HEAD') == (name, code), 'Merged Android version mismatch')
    sha = git('rev-parse', 'HEAD')
    release = f'{tag}-interval.{sha[:12]}'
    print(f'{tag} ({upstream}) -> {release} ({sha})')
    if reproduce:
        require(sha == env['EXPECTED_SHA'] and upstream == env['EXPECTED_UPSTREAM'],
                'Candidate changed during build')
    elif sha == env['GITHUB_SHA']:
        data, released, released_name, released_code = published()
        if current(released, upstream):
            print(f"Already published as {data['tag_name']}; skipping build and publish")
            audit(data, released_name, released_code)
            return
    if env.get('AUDIT_ONLY') == 'true':
        print('Pending release; audit deferred and publication disabled')
        return
    if api(f'{FORK}/releases/tags/{release}', missing_ok=True):
        require(not reproduce, 'Release appeared during build')
        print('Already published; skipping build and publish')
        return
    with open(env['GITHUB_OUTPUT'], 'a') as output:
        print(f'candidate={sha}\nupstream={upstream}\ntag={release}\nversion={name}\ncode={code}', file=output)


def publish():
    sha = git('rev-parse', 'HEAD')
    tag = env['RELEASE_TAG']
    upstream = env['EXPECTED_UPSTREAM']
    name, code = version('HEAD')
    require(sha == env['EXPECTED_SHA'] and tag == f'v{name}-interval.{sha[:12]}', 'Wrong target')
    assets = Path(env['RUNNER_TEMP']) / 'signed'
    sp.run(['sha256sum', '-c', 'SHA256SUMS'], cwd=assets, check=True)
    upstream_tag = latest()
    require(upstream_tag == f'v{name}', 'Upstream stable release changed before push')
    check_main()
    require(fetch_upstream(upstream_tag) == upstream, 'Upstream tag changed before push')
    # Both refs advance together, never force. Retry also works after a release API failure.
    git('-c', 'credential.helper=', '-c', 'credential.helper=!gh auth git-credential',
        'push', '--atomic', 'origin', 'HEAD:refs/heads/main', f'HEAD:refs/tags/{tag}')
    require(api(f'{FORK}/git/ref/heads/main')['object']['sha'] == sha and
            api(f'{FORK}/git/ref/tags/{tag}')['object']['sha'] == sha, 'Unexpected published refs')
    notes = f'''Based on https://github.com/{UPSTREAM}/releases/tag/v{name} ({upstream}).
Fork commit: {sha}. Android versionCode: {code}. Verify the APK with SHA256SUMS.

Same package as FlashDim, different signing key. Uninstall other builds first (this clears app data).
Timing is approximate and limited by Android and the device's flashlight hardware.
Warning: flashing lights can trigger seizures. Avoid use near anyone sensitive to flashing lights.'''
    sp.run(['gh', 'release', 'create', tag, '--repo', FORK, '--verify-tag', '--latest',
            '--title', f'FlashDim Interval {name}', '--notes', notes,
            'FlashDim-Interval.apk', 'SHA256SUMS'], cwd=assets, check=True)


if __name__ == '__main__':
    require(env['GITHUB_REPOSITORY'].lower() == FORK.lower() and env['GITHUB_REF'] == 'refs/heads/main'
            and env['GITHUB_EVENT_NAME'] in ('schedule', 'workflow_dispatch'), 'Wrong workflow context')
    mode = sys.argv[1]
    if mode == 'publish':
        publish()
    elif mode == 'record':
        record()
    else:
        require(mode in ('prepare', 'reproduce'), 'Unknown operation')
        prepare(mode == 'reproduce')
