#!/usr/bin/env python3
"""Steekproef op onbedekte gezichten: Haar-cascades (voor- en zijaanzicht) op elk n-de beeld van een video, plus een kopie van de beelden met treffers voor handmatige controle.
Gebruik: check-faces.py <video> <stap-in-beelden> [<uitmap>]. Haar vindt kleine zijgezichten slecht; dit is een aanvulling op de handmatige beoordeling van contactvellen, geen bewijs."""
import sys, cv2, os
v, step = sys.argv[1], int(sys.argv[2]); out = sys.argv[3] if len(sys.argv) > 3 else None
cs = [cv2.CascadeClassifier(cv2.data.haarcascades + n) for n in ('haarcascade_frontalface_default.xml', 'haarcascade_profileface.xml', 'haarcascade_frontalface_alt2.xml')]
cap = cv2.VideoCapture(v); n = 0; hits = 0; checked = 0
while True:
    ok, f = cap.read()
    if not ok: break
    if n % step == 0:
        g = cv2.equalizeHist(cv2.cvtColor(f, cv2.COLOR_BGR2GRAY)); checked += 1; found = []
        for c in cs:
            for flip in (False, True):
                gg = cv2.flip(g, 1) if flip else g
                r = c.detectMultiScale(gg, 1.1, 5, minSize=(24, 24))
                found += [(x, y, w, h) for (x, y, w, h) in r]
        if found:
            hits += 1
            if out:
                os.makedirs(out, exist_ok=True)
                for (x, y, w, h) in found: cv2.rectangle(f, (x, y), (x + w, y + h), (0, 0, 255), 3)
                cv2.imwrite(f'{out}/hit-{n:05d}.jpg', f)
    n += 1
print(f'{v}: {checked} beelden gecontroleerd, {hits} met treffers')
