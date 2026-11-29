"""Beperk het aantal ONNX Runtime-threads per proces (ROEI_ORT_THREADS), zodat meerdere workers elkaar niet verstikken.
Moet voor het bouwen van de modellen worden geimporteerd; rtmlib maakt zelf de InferenceSession."""
import os

import onnxruntime as ort

_N = int(os.environ.get('ROEI_ORT_THREADS', '0'))
_Orig = ort.InferenceSession


class _Session(_Orig):
    def __init__(self, path_or_bytes, sess_options=None, providers=None, **kw):
        if sess_options is None:
            sess_options = ort.SessionOptions()
            if _N > 0:
                sess_options.intra_op_num_threads = _N
        super().__init__(path_or_bytes, sess_options, providers=providers, **kw)


if _N > 0:
    ort.InferenceSession = _Session
