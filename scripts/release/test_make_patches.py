import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import make_patches as mp  # noqa: E402


class VersionOrder(unittest.TestCase):
    def test_nightlies_sort_below_their_release(self):
        order = ["2.0.0", "2.1.0-nightly.1", "2.1.0-nightly.2", "2.1.0", "2.1.1-nightly.1", "2.1.1", "2.10.0"]
        self.assertEqual(order, sorted(reversed(order), key=mp.sort_key))

    def test_old_releases_parse(self):
        for version in ["0.4.1", "1.1.4", "2.0.0-nightly.4"]:
            self.assertEqual(version, version if mp.sort_key(version) else None)

    def test_rejects_other_shapes(self):
        for bad in ["2.1", "v2.1.0", "2.1.0-rc1", "2.1.0-nightly"]:
            with self.assertRaises(ValueError):
                mp.sort_key(bad)

    def test_stable_detection(self):
        self.assertTrue(mp.is_stable("2.0.0"))
        self.assertFalse(mp.is_stable("2.0.0-nightly.4"))


if __name__ == "__main__":
    unittest.main()
