import unittest

import check_git_identity as cgi


class CheckGitIdentityTest(unittest.TestCase):
    def test_clean_bitmere_commit_passes(self):
        errors = cgi.check_commit_data(
            "abc1234567890",
            "bitmere",
            "358134869+bitmere@users.noreply.github.com",
            "bitmere",
            "358134869+bitmere@users.noreply.github.com",
            "chore: tidy settings spacing\n\nKeep layout tokens shared.\n",
        )
        self.assertEqual(errors, [])

    def test_allowed_github_and_cursor_committers_pass(self):
        for email in (
            "cosmiccrestmatrix@gmail.com",
            "noreply@github.com",
            "cursoragent@cursor.com",
        ):
            errors = cgi.check_identity("committer", "ok", email, "test")
            self.assertEqual(errors, [], f"Expected {email} to be allowed")

    def test_rejects_co_authored_by_trailer(self):
        msg = "feat: tweak card\n\nCo-authored-by: Someone <someone@example.com>\n"
        errors = cgi.check_message(msg, "test")
        self.assertEqual(len(errors), 1)
        self.assertIn("forbidden attribution/certificate trailer", errors[0])

    def test_rejects_signed_off_by_and_other_trailers(self):
        for trailer in (
            "Signed-off-by: Dev <dev@example.com>",
            "Generated-by: Tool <tool@example.com>",
            "Assisted-by: Bot <bot@example.com>",
            "Reviewed-by: Peer <peer@example.com>",
            "Acked-by: Peer <peer@example.com>",
        ):
            errors = cgi.check_message(f"fix: minor\n\n{trailer}\n", "test")
            self.assertEqual(len(errors), 1, f"Expected failure for {trailer}")

    def test_rejects_ai_credit_footer(self):
        errors = cgi.check_message("feat: ui\n\nGenerated with Claude Code\n", "test")
        self.assertEqual(len(errors), 1)
        self.assertIn("forbidden AI-credit footer", errors[0])

    def test_rejects_local_hostname_in_message_or_identity(self):
        self.assertTrue(cgi.check_message("fix: test from dev-laptop.local\n", "test"))
        self.assertTrue(cgi.check_identity("author", "Dev", "dev@my-machine.local", "test"))

    def test_rejects_personal_email(self):
        errors = cgi.check_identity("author", "Person", "person@gmail.com", "test")
        self.assertEqual(len(errors), 1)
        self.assertIn("disallowed author email", errors[0])

    def test_ignores_git_comment_lines(self):
        msg = "fix: clean\n# Co-authored-by: ignored comment\n"
        self.assertEqual(cgi.check_message(msg, "test"), [])


if __name__ == "__main__":
    unittest.main()
