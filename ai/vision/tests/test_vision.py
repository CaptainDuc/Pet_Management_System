import unittest

from fastapi import HTTPException

import main


class VisionTests(unittest.TestCase):
    def test_no_prediction_without_model(self):
        self.assertEqual(main.read_root(), {"status": "disabled", "modelConfigured": False})
        with self.assertRaises(HTTPException) as error:
            main.analyze_image()
        self.assertEqual(error.exception.status_code, 503)
        self.assertNotIn("breed", error.exception.detail)
