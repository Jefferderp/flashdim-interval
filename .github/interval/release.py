"""Only invoke on disposable, detached Actions checkouts. No Gradle here."""
import json
import os
import re
import subprocess as sp
import sys
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

FORK = 'Jefferderp/flashdim-interval'
UPSTREAM = 'cyb3rko/flashdim'
PROTECTED = ('.github/workflows', '.github/interval')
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


def latest():
    data = api(f'{UPSTREAM}/releases/latest')
    tag = data['tag_name']
    require(data['draft'] is False and data['prerelease'] is False and
            data['published_at'] and re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag),
            'Not a stable upstream GitHub release')
    return tag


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


def merge(upstream, tag):
    status = sp.run(['git', 'merge-base', '--is-ancestor', upstream, 'HEAD']).returncode
    if status == 0:
        return
    require(status == 1, 'Cannot determine ancestry')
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
    git('add', '-A', '--', *PROTECTED)
    git('restore', '--source=HEAD', '--staged', '--worktree', '--', *PROTECTED)
    require(not git('ls-files', '-u'), 'Merge conflict outside fork automation; resolve manually')
    git('diff', '--exit-code', 'HEAD', '--', *PROTECTED)
    git('commit', '-m', f'Merge {UPSTREAM} {tag}')


def prepare(reproduce):
    check_main()
    require(git('rev-parse', 'HEAD') == env['GITHUB_SHA'] and
            git('rev-parse', '--abbrev-ref', 'HEAD') == 'HEAD' and not git('status', '--porcelain'),
            'Need a clean detached event checkout')
    tag = latest()
    git('fetch', '--no-tags', f'https://github.com/{UPSTREAM}.git', f'refs/tags/{tag}')
    upstream = git('rev-parse', 'FETCH_HEAD^{commit}')
    name, code = version(upstream)
    previous, old_code = version('HEAD')
    require(tag == 'v' + name, 'Upstream tag/version mismatch')
    if (name, code) != (previous, old_code):
        require(tuple(map(int, name.split('.'))) > tuple(map(int, previous.split('.')))
                and code > old_code, 'Refusing version rollback or reused versionCode')
    merge(upstream, tag)
    require(version('HEAD') == (name, code), 'Merged Android version mismatch')
    sha = git('rev-parse', 'HEAD')
    release = f'{tag}-interval.{sha[:12]}'
    print(f'{tag} ({upstream}) -> {release} ({sha})')
    if reproduce:
        require(sha == env['EXPECTED_SHA'] and upstream == env['EXPECTED_UPSTREAM'],
                'Candidate changed during build')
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
    check_main()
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
    else:
        require(mode in ('prepare', 'reproduce'), 'Unknown operation')
        prepare(mode == 'reproduce')
