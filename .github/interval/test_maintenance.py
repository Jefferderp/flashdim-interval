"""Offline regression tests: python3 -B .github/interval/test_maintenance.py"""
import hashlib
import os
import tempfile
import unittest
from contextlib import chdir
from pathlib import Path
from unittest.mock import patch

import release as r


class Maintenance(unittest.TestCase):
    def setUp(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory())).resolve()
        self.output = root / 'output'
        self.enterContext(patch.dict(os.environ, GIT_ALLOW_PROTOCOL='file', CERT_SHA256='a' * 64,
                                     GITHUB_OUTPUT=str(self.output), GITHUB_RUN_ID='123', AUDIT_ONLY='false'))
        self.enterContext(chdir(root))
        r.git('init', '-q', '--bare', 'origin')
        r.git('init', '-q', '-b', 'main', 'fork')
        self.enterContext(chdir(root / 'fork'))
        r.git('config', 'user.name', 'Tester')
        r.git('config', 'user.email', 'test@example.invalid')
        r.git('remote', 'add', 'origin', str(root / 'origin'))
        r.git('config', f'url.{root / "fork"}.insteadOf', f'https://github.com/{r.UPSTREAM}.git')
        self.base = self.commit('app/build.gradle.kts', 'versionName = "1.0.0"\nversionCode = 1\n')
        r.git('checkout', '-q', '--detach')
        r.git('tag', 'v1.0.0')
        self.stable = dict(tag_name='v1.0.0', draft=False, prerelease=False, published_at='ok')
        tag = 'v1.0.0-interval.' + self.base[:12]
        r.git('tag', tag)
        digest = 'b' * 64
        checksum = hashlib.sha256(f'{digest}  {r.APK}\n'.encode()).hexdigest()
        self.release: dict = dict(self.stable, tag_name=tag, id=1, assets=[
            dict(name=r.APK, state='uploaded', digest='sha256:' + digest),
            dict(name='SHA256SUMS', state='uploaded', digest='sha256:' + checksum)])
        self.commit('.github/interval/release.py', 'maintenance')
        self.enterContext(patch.object(r, 'api', side_effect=self.api))

    def api(self, path, missing_ok=False):
        if missing_ok and path.startswith(f'{r.FORK}/releases/tags/'):
            return {}
        return {f'{r.FORK}/git/ref/heads/main': {'object': {'sha': r.git('rev-parse', 'HEAD')}},
                f'{r.UPSTREAM}/releases/latest': self.stable,
                f'{r.FORK}/releases/latest': self.release}[path]

    def commit(self, path, text):
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        Path(path).write_text(text)
        r.git('add', path)
        r.git('commit', '-qm', 'fixture')
        os.environ['GITHUB_SHA'] = r.git('rev-parse', 'HEAD')
        return os.environ['GITHUB_SHA']

    def test_report_and_repeat(self):
        self.assertTrue(r.due())
        os.environ['VERIFIED_AUDIT'] = r.evidence(self.release)[0]
        r.record()
        recorded = r.git('rev-parse', 'HEAD')
        self.assertEqual(r.git('diff', '--name-only', 'HEAD^', 'HEAD'), r.REPORT)
        self.assertEqual(r.git('ls-remote', 'origin', 'refs/heads/main').split()[0], recorded)
        with self.assertRaisesRegex(SystemExit, 'main advanced'):
            r.record()
        os.environ['GITHUB_SHA'] = recorded
        r.record()
        r.prepare(False)
        self.assertFalse(self.output.exists())
        self.assertEqual(r.git('rev-parse', 'HEAD'), recorded)

    def test_boundary_failure_retry(self):
        first = self.commit(r.REPORT, 'prior audit')
        day = int(r.git('log', '-1', '--format=%ct')) // 86400
        self.commit('README.md', 'unrelated')
        with patch('time.time', return_value=(day + 30) * 86400 - 1):
            self.assertFalse(r.due())
        self.release['assets'].pop()
        for offset in (30, 31):
            with patch('time.time', return_value=(day + offset) * 86400):
                self.assertTrue(r.due())
                with self.assertRaisesRegex(SystemExit, 'checksum'):
                    r.prepare(False)
                self.assertFalse(self.output.exists())
                self.assertEqual(r.git('log', '-1', '--format=%H', '--', r.REPORT), first)

    def test_changed_evidence(self):
        os.environ['VERIFIED_AUDIT'] = r.evidence(self.release)[0]
        self.release['id'] += 1
        with self.assertRaisesRegex(SystemExit, 'changed since verification'):
            r.record()
        self.assertFalse(Path(r.REPORT).exists())

    def test_pending_release(self):
        sha = self.commit('app/feature', 'changed')
        with patch.dict(os.environ, AUDIT_ONLY='true'):
            r.prepare(False)
        self.assertFalse(self.output.exists())
        r.prepare(False)
        self.assertIn(f'candidate={sha}\n', self.output.read_text())
        self.assertNotIn('audit=', self.output.read_text())


if __name__ == '__main__':
    unittest.main()
