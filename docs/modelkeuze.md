# Modelkeuze en licenties (fase 1c-B, lab)

Dit document hoort bij de offline modelvergelijking in `lab/eval/py/` (persoonsdetector + top-down pose, zie `PLAN.md` fase 1c).
Alle modellen hier zijn **alleen voor het lab** gebruikt. Voor een release in de app is een aparte licentiecontrole nodig; zie het
slot ("Conclusie voor de release") voor wat nu al duidelijk is en wat niet.

Stand: 2026-11-28. Bronnen zijn op die datum opgehaald; aanhalingen zijn letterlijk (Engels). Wat ik **niet** kon verifiëren staat er
expliciet bij als "niet geverifieerd". Ik raad niets aan wat niet in een bron staat.

## Gebruikte componenten

| Onderdeel | Wat | Bestand / bron (URL), SHA-256 van de download |
|---|---|---|
| Runtime | rtmlib 0.0.16 (PyPI) + onnxruntime 1.32.0 | `lab/eval/py/requirements.txt` |
| Detector | RTMDet-m 640x640, klasse persoon (`rtmdet_m_8xb32-100e_coco-obj365-person`) | `https://download.openmmlab.com/mmpose/v1/projects/rtmposev1/onnx_sdk/rtmdet_m_8xb32-100e_coco-obj365-person-235e8209.zip`, zip `716262a99aec134232e2420ae2b1c5bd4a5c0c9a0bd5484067cd1920f881f32e`, `end2end.onnx` `4f4d7e07350b1753299111d1ae500fd64447a5b0e38e4bacbefab6573c742d30` |
| Pose a | RTMPose-m body7, 256x192, 17 COCO-punten | `.../onnx_sdk/rtmpose-m_simcc-body7_pt-body7_420e-256x192-e48f03d0_20230504.zip`, zip `f7fbb6c5c11a1bb70f3d445e4ddec5d144ea89ad5649c081ef976f9b24a0b741`, onnx `5c0a4bf67953e6d2ac43ce15e77dc9d5d354ae18430a47d2c5963a7bc5683e3c` |
| Pose b | RTMPose-m halpe26, 256x192, 26 punten (hiel, grote en kleine teen) | `.../onnx_sdk/rtmpose-m_simcc-body7_pt-body7-halpe26_700e-256x192-4d3e73dd_20230605.zip`, zip `55b81170e236040b59fc792ad0a8315301ac4c079a3bdb1095d838aad3088d18`, onnx `26f3a19e61304a600dfb82d1001d41d24343b89fc70a33ffc84657e0b0bf2ecf` |
| Pose c (bovengrens) | ViTPose-B, COCO 17 punten, ONNX-export van easy_ViTPose | `https://huggingface.co/JunkyByte/easy_ViTPose/resolve/main/onnx/coco/vitpose-b-coco.onnx`, `26e215fd6e27305824f13db0a0d0b597c3c4adf030dd66cbadf2228256f4af25` |

De hashes worden bij de eerste run ook door `lab/eval/py/roeipy/models.py` in de cache vastgelegd (`/cache/<model>/meta.json`) en staan in elk `raw.json`
onder `model`. `.../onnx_sdk/` is steeds `https://download.openmmlab.com/mmpose/v1/projects/rtmposev1/onnx_sdk/`.

Keuzes: RTMDet-m 640 is gekozen (D-FINE-S zit niet in rtmlib 0.0.16; rtmlib kent YOLOX, RTMDet en RF-DETR). ViTPose-B is haalbaar via rtmlib
(`rtmlib.ViTPose`) met de easy_ViTPose ONNX-export; het is zwaar op CPU (ca. 6x trager dan RTMPose-m), vandaar een kortere analyseduur en minder clips.
ViTPose++-B is niet gebruikt (geen kant-en-klare ONNX in dit ecosysteem gevonden).

## Licenties van de code

| Component | Licentie | Bron |
|---|---|---|
| rtmlib | Apache-2.0 | `https://raw.githubusercontent.com/Tau-J/rtmlib/main/LICENSE` (Apache License 2.0); metadata van de PyPI-wheel: `License: Apache License 2.0` |
| MMPose / RTMPose / RTMDet-configs | Apache-2.0 | `https://raw.githubusercontent.com/open-mmlab/mmpose/main/LICENSE`; MMDetection (RTMDet): `.../open-mmlab/mmdetection/main/LICENSE`, ook Apache 2.0 |
| ViTPose (code) | Apache-2.0 | `https://raw.githubusercontent.com/ViTAE-Transformer/ViTPose/main/LICENSE`; GitHub licentie-API: `Apache-2.0` |
| easy_ViTPose (ONNX-export en code) | Apache-2.0 | `https://raw.githubusercontent.com/JunkyByte/easy_ViTPose/main/LICENSE`; GitHub licentie-API: `Apache-2.0` |
| ONNX Runtime | MIT (niet apart opgehaald; standaardlicentie van het project) | niet geverifieerd in deze sessie |

## Licenties en trainingsdata van de gewichten

### Wat de bronnen zelf zeggen

rtmlib README (`https://github.com/Tau-J/rtmlib`, sectie "Commercial Use Statement"):

> "Both the rtmlib repository and the RTMPose series of codes follow the Apache-2.0 open-source license. Commercial software is free to use the software code released under Apache-2.0 without the need to open-source your own code, as long as the original source of the code is properly credited."
>
> "For model weights trained on non-commercial datasets(e.g. COCO-WholeBody), please refer to [this](https://github.com/Tau-J/rtmlib/issues/65)."
>
> "If you intend to use this project (especially model weights) for commercial purposes, please carefully review the datasets used for training and their applicable license terms, and contact the respective dataset authors or maintainers for authorization and consultation."

Dus: **de code is Apache-2.0; voor de gewichten geeft de maker uitdrukkelijk geen vrijgave voor commercieel gebruik** en verwijst naar de licenties van de trainingsdata.

MMPose RTMPose README (`https://github.com/open-mmlab/mmpose/blob/main/projects/rtmpose/README.md`, sectie Body 2D / Body8):

> "`*` denotes model trained on 7 public datasets: AI Challenger, MS COCO, CrowdPose, MPII, sub-JHMDB, Halpe, PoseTrack18"
>
> (26 keypoints) "Models are trained and evaluated on `Body8`."
>
> "Since all models are trained on multi-domain combined datasets for practical applications, results are **not** suitable for academic comparison."

Beide RTMPose-m-gewichten die wij gebruiken (`*`, body7 en body7-halpe26) zijn dus getraind op de combinatie van AI Challenger, MS COCO, CrowdPose, MPII,
sub-JHMDB, Halpe en PoseTrack18. Het halpe26-model komt uit dezelfde "body7"-voorgetrainde familie (`..._pt-body7-halpe26_...`) en gebruikt Halpe-annotaties
voor de teen- en hielpunten.

### Wat ik kon vaststellen over de trainingsdata

| Dataset | Wat gevonden is |
|---|---|
| Halpe-FullBody (bron van heel- en teenpunten; trainings-afbeeldingen uit HICO-DET, val uit COCO) | De repo `Fang-Haoshu/Halpe-FullBody` heeft **geen licentiebestand** (GitHub-licentie-API: "Not Found") en de README noemt geen voorwaarden. De dataset is gemaakt door dezelfde groep als AlphaPose (SJTU); de AlphaPose-licentie (`https://raw.githubusercontent.com/MVIG-SJTU/AlphaPose/master/LICENSE`) luidt: "ACADEMIC OR NON-PROFIT ORGANIZATION NONCOMMERCIAL RESEARCH USE ONLY" en geeft "a personal, non-exclusive, non-transferable license to use the Software for noncommercial research purposes". Die licentie geldt voor de AlphaPose-**software**, niet bewezen voor de Halpe-data. **Status Halpe-data: onduidelijk.** |
| MS COCO | Termenpagina `https://cocodataset.org/#termsofuse` was met een eenvoudige download niet leesbaar. **Niet geverifieerd.** |
| AI Challenger, CrowdPose, MPII, sub-JHMDB, PoseTrack18, Objects365 | Niet geverifieerd: voorwaarden niet automatisch op te halen (MPII-, PoseTrack- en Objects365-pagina's gaven geen leesbare licentietekst; CrowdPose-repo is verplaatst). Moeten handmatig nagelopen worden. |
| RTMDet-m `coco-obj365-person` | Bestandsnaam wijst op COCO + Objects365 (alleen klasse persoon); afgeleid uit de naam, **niet** uit een bron met trainingsdetails bevestigd. Voorwaarden Objects365: niet geverifieerd. |
| ViTPose-B COCO (easy_ViTPose) | Hugging Face README van `JunkyByte/easy_ViTPose`: "Refer to official https://github.com/ViTAE-Transformer/ViTPose/blob/main/LICENSE for model license" (= Apache-2.0 voor de code). De gewichten zijn een conversie van de ViTPose-checkpoints; of het ViTPose-B-COCO-checkpoint op COCO alleen is getraind en onder welke voorwaarden, heb ik niet in een bron bevestigd. Trainingsdata-voorwaarden van COCO: niet geverifieerd. |

## Conclusie voor de release

- Voor **lab/onderzoek** is er geen bezwaar: code is Apache-2.0 en we verspreiden de gewichten niet (ze staan in een Docker-volume, niet in git).
- Voor **verspreiding in de Android-app** is de status **niet vrijgegeven**:
  1. de makers zelf waarschuwen dat de gewichten aan de voorwaarden van de trainingsdata gebonden zijn;
  2. voor Halpe (relevant voor het halpe26-model, dus voor hiel en teen) is er geen vindbare licentie en de verwante AlphaPose-licentie is niet-commercieel;
  3. voor de overige datasets is niet geverifieerd wat de voorwaarden zijn.
- Open actie (beslispunt voor de opdrachtgever): per trainingsdataset de voorwaarden nalopen of een schriftelijke bevestiging van de makers vragen
  (rtmlib-issue #65 noemt dit pad), of op termijn zelf trainen/finetunen op eigen en vrij gelicentieerde data (bijv. de eigen geannoteerde roeibeelden).
  Het MediaPipe-model blijft tot die tijd het veilige referentiepunt voor de app.
