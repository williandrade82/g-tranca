"""Gera a foto de perfil e os 9 posts do kit do Instagram a partir das artes e fontes do próprio jogo.

Uso: py -3 docs/instagram/fonte/gerar.py [02 perfil ...]   (sem argumentos, gera tudo; Pillow, numpy, scipy e Google Chrome necessários)
Os textos dos posts ficam em main(). Os HTML e recortes intermediários vão para uma pasta temporária.
"""
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
KIT = ROOT / "docs" / "instagram"
RES = ROOT / "app/src/main/res"
CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"
sys.path.insert(0, str(ROOT / "tools"))
from cortar_personagens import clean_alpha, split_figures  # noqa: E402

TMP = Path(tempfile.mkdtemp(prefix="kit-instagram-"))
POOL = ThreadPoolExecutor(max_workers=4)  # 4 navegadores por vez
JOBS = []
ONLY = tuple(sys.argv[1:])


def uri(path):
    return Path(path).resolve().as_uri()


def figure(sheet, pose):
    """Recorta um robô da folha original, na resolução cheia."""
    im = clean_alpha(Image.open(ROOT / "docs/personagens" / f"{sheet}.png").convert("RGBA"))
    mask = split_figures(im)[pose]
    px = np.array(im)
    px[~mask] = 0
    out = Image.fromarray(px)
    out = out.crop(out.getbbox())
    path = TMP / f"{sheet}-{pose}.png".replace(" ", "")
    out.save(path)
    return uri(path)


def screen(name):
    """Tela do app sem a barra de status do emulador."""
    im = Image.open(ROOT / "docs/assets/telas" / f"{name}.png").convert("RGB")
    path = TMP / f"{name}.png"
    im.crop((0, 60, im.width, im.height)).save(path)
    return uri(path)


FONT = uri(RES / "font")
CSS = f"""
@font-face{{font-family:Cinzel;src:url({FONT}/cinzel.ttf);font-weight:400 900}}
@font-face{{font-family:Poppins;src:url({FONT}/poppins_medium.ttf);font-weight:500}}
@font-face{{font-family:Poppins;src:url({FONT}/poppins_semibold.ttf);font-weight:600}}
@font-face{{font-family:Poppins;src:url({FONT}/poppins_bold.ttf);font-weight:700}}
*{{box-sizing:border-box;margin:0}}
body{{width:1080px;height:1350px;overflow:hidden;position:relative;font:500 38px/1.35 Poppins;color:#F5EFE3;background:#14307F}}
body>*{{position:absolute}}
.rays{{inset:0;background:repeating-conic-gradient(from 0deg at 50% 46%,#ffffff12 0 7.5deg,transparent 7.5deg 15deg)}}
h1{{font:800 84px/1.08 Cinzel;left:90px;right:90px;text-wrap:balance}}
.c{{text-align:center}} .gold{{color:#F5C542}}
.card{{width:122px;height:172px;border-radius:13px;background:#FFFBF2;border:2px solid #B9AE96;color:#1B1B1B;position:relative;
  box-shadow:0 7px 12px #0006;font:700 45px/1 Poppins;padding:11px 0 0 12px;flex:none}}
.card.r{{color:#C0263C}} .card i{{position:absolute;font:400 78px/1 "Segoe UI Symbol";right:9px;bottom:10px}}
.card.w{{outline:7px solid #F5C542}}
.row{{display:flex;gap:7px;left:90px}}
.big .card{{width:250px;height:352px;font-size:92px;padding:20px 0 0 24px;border-radius:24px}} .big .card i{{font-size:170px;right:20px;bottom:20px}}
.phone{{border:13px solid #0b1020;border-radius:34px;overflow:hidden;box-shadow:0 24px 50px #0007;background:#081634}}
.phone img{{width:100%;display:block}}
"""


def card(rank, suit, extra=""):
    return f'<div class="card {"r" if suit in "♥♦" else ""} {extra}">{rank}<i>{suit}&#xFE0E;</i></div>'


def render(name, *args, **kwargs):
    if ONLY and not name.startswith(ONLY):
        return
    JOBS.append(POOL.submit(render_now, name, *args, **kwargs))


def render_now(name, body, style="", size=(1080, 1350), out=None):
    html = TMP / f"{name}.html"
    html.write_text(f"<!doctype html><meta charset=utf-8><style>{CSS}{style}</style><body>{body}", encoding="utf-8")
    target = out or KIT / "posts" / f"{name}.png"
    subprocess.run([CHROME, "--headless=new", f"--user-data-dir={TMP / ('chrome-' + name)}", "--no-first-run", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
                    f"--window-size={size[0]},{size[1]}", "--virtual-time-budget=4000", f"--screenshot={target}",
                    html.as_uri()], check=True, capture_output=True, timeout=90)
    im = Image.open(target).convert("RGB")
    assert im.size == size, (name, im.size)
    im.save(target, optimize=True)
    print(target.relative_to(ROOT))


def bot(name, sheet, title, quote, style_line, bg, ink, size, width):
    """Pôster de um robô: nome gigante atrás da figura, bordão na faixa de baixo."""
    render(name, f"""<div class=rays></div>
<div class=c style="left:0;right:0;top:78px;font:700 {size}px/1 Poppins;letter-spacing:-.03em;color:{ink}">{title}</div>
<img src="{figure(sheet, 'apresentacao')}" style="width:{width}px;left:{(1080 - width) // 2}px;bottom:350px;filter:drop-shadow(0 12px 22px #0007)">
<div style="left:0;right:0;bottom:0;height:350px;background:#F5EFE3"></div>
<div class=c style="left:90px;right:90px;bottom:0;height:350px;display:flex;flex-direction:column;justify-content:center;gap:20px;color:#081634">
<div style="font:800 54px/1.14 Cinzel;text-wrap:balance">“{quote}”</div><div style="font-size:36px;text-wrap:balance">{style_line}</div></div>""",
           f"body{{background:{bg}}}")


def main():
    draw = RES / "drawable-nodpi"
    render("perfil", f"""<div class=rays></div><img src="{uri(ROOT / 'design/icone/emblema.png')}" style="width:650px;left:215px;top:195px;filter:drop-shadow(0 16px 26px #0008)">""",
           "body{height:1080px;background:radial-gradient(circle,#2F5FD6,#14307F 72%)}.rays{background:repeating-conic-gradient(from 0deg at 50% 50%,#ffffff14 0 7.5deg,transparent 7.5deg 15deg)}",
           (1080, 1080), KIT / "perfil.png")

    render("01-a-mesa-esta-pronta", f"""<div class=rays></div>
<h1 class=c style="top:92px;font-size:96px">Falta você<br>nesta mesa</h1>
<img src="{uri(ROOT / 'docs/assets/all-bots-sem-fundo.png')}" style="width:1060px;left:10px;top:372px;filter:drop-shadow(0 14px 24px #0007)">
<div style="left:0;right:0;top:978px;bottom:0;background:#081634"></div>
<div class="c gold" style="left:0;right:0;top:1020px;font:800 104px/1.1 Cinzel">TRANCA-BOT</div>
<div class=c style="left:90px;right:90px;top:1152px">O jogo de tranca da família.<br>Em breve para Android.</div>""",
           "body{background:radial-gradient(circle at 50% 46%,#2F5FD6,#14307F 75%)}")

    render("02-seja-testador", f"""<div class=rays></div>
<h1 style="top:92px;color:#081634;font-size:100px">Procuram-se testadores</h1>
<img src="{figure('04 - alternativo - maduro', 'apresentacao')}" style="width:900px;left:90px;bottom:480px;filter:drop-shadow(0 12px 20px #0005)">
<div style="left:0;right:0;bottom:0;height:480px;background:#081634"></div>
<div style="left:90px;right:90px;bottom:0;height:480px;display:flex;flex-direction:column;justify-content:center;gap:26px">
<div style="font:600 46px/1.3 Poppins">Tem Android e conta Google?<br>Jogue de graça antes do lançamento.</div>
<div>Deixe o jogo instalado por 14 dias e conte o que achou.</div>
<div class=gold style="font:700 41px/1.2 Poppins">www.funnyandplay.com.br/testadores</div></div>""",
           "body{background:#F5C542}.rays{background:repeating-conic-gradient(from 0deg at 50% 46%,#ffffff40 0 7.5deg,transparent 7.5deg 15deg)}")

    bot("03-conheca-bolt", "01 - jovem - senior", "BOLT", "Bora fechar essa mesa!",
        "Habilidoso e sagaz: lê o que você descarta.", "radial-gradient(circle at 50% 46%,#8fd0f7,#3f8fd0)", "#14307F", 390, 900)

    limpa = "".join(card(r, "♥") for r in ("4", "5", "6", "7", "8", "9", "10"))
    suja = "".join(card(r, "♠", "w" if r == "2" else "") for r in ("4", "5", "6", "2", "8", "9", "10"))
    render("04-canastra-limpa-ou-suja", f"""<h1 style="top:92px">Canastra limpa ou suja?</h1>
<div style="left:90px;right:90px;top:300px">Canastra é um jogo de 7 cartas ou mais.</div>
<div style="left:90px;right:90px;top:412px;display:flex;justify-content:space-between;align-items:baseline"><b style="font-size:54px">Limpa</b><b class=gold style="font-size:64px">+200 pontos</b></div>
<div class=row style="top:512px">{limpa}</div><div style="left:90px;top:704px">Sem coringa.</div>
<div style="left:90px;right:90px;top:832px;display:flex;justify-content:space-between;align-items:baseline"><b style="font-size:54px">Suja</b><b class=gold style="font-size:64px">+100 pontos</b></div>
<div class=row style="top:932px">{suja}</div><div style="left:90px;top:1128px">Com coringa: aqui, o 2 faz o papel do 7.</div>
<div style="left:90px;top:1222px;font-size:30px;color:#cfe3d8">Tranca-Bot, regra Clássica</div>""",
           "body{background:radial-gradient(circle at 50% 40%,#17664f,#0F4A3A 55%,#08291F)}")

    bot("05-conheca-domino", "02 - sobrio - senior", "DOMINO", "Cada carta tem seu propósito.",
        "Sóbrio e conservador: só descarta o que é seguro.", "radial-gradient(circle at 50% 46%,#a3294a,#5c0f23)", "#F5C542", 222, 900)

    render("06-cada-um-no-seu-celular", f"""<h1 style="top:92px;color:#14307F;font-size:80px">Cada um no seu celular, todos na mesma mesa</h1>
<div class=phone style="width:400px;height:800px;left:60px;top:560px;transform:rotate(-9deg)"><img src="{screen('09b-mesa-com-lixo-e-jogadas')}"></div>
<div class=phone style="width:400px;height:800px;left:620px;top:560px;transform:rotate(9deg)"><img src="{screen('09-mesa-de-jogo')}"></div>
<div class=phone style="width:440px;height:880px;left:320px;top:440px"><img src="{screen('09c-mesa-com-jogos-baixados')}"></div>
<div style="left:0;right:0;bottom:0;height:270px;background:#14307F"></div>
<div class=c style="left:90px;right:90px;bottom:0;height:270px;display:flex;flex-direction:column;justify-content:center;gap:12px">
<b style="font-size:52px;line-height:1.2">Até 4 pessoas, sem internet</b><div>Os celulares se conectam por perto.</div></div>""",
           "body{background:#F5EFE3}")

    bot("07-conheca-turbo", "03 - atleta - senior", "TURBO", "Agora é pra valer!",
        "Agressivo: abre jogo rápido e bate cedo.", "radial-gradient(circle at 50% 46%,#2F5FD6,#102A5C)", "#FF9A3D", 272, 900)

    render("08-tres-vermelho-tres-preto", f"""<h1 style="top:92px">Nem todo 3 é igual</h1>
<div style="left:90px;right:90px;top:222px">Nenhum 3 entra em jogo, mas todos mexem na partida.</div>
<div class=big style="left:90px;top:392px">{card('3', '♥')}</div>
<div style="left:390px;right:90px;top:392px;height:352px;display:flex;flex-direction:column;justify-content:center;gap:12px"><b style="font-size:54px;line-height:1.15">3 vermelho</b>
<div><b class=gold>+100</b> se o seu lado tiver canastra no fim.<br><b class=gold>−100</b> se não tiver.</div></div>
<div class=big style="left:90px;top:806px">{card('3', '♠')}</div>
<div style="left:390px;right:90px;top:806px;height:352px;display:flex;flex-direction:column;justify-content:center;gap:12px"><b style="font-size:54px;line-height:1.15">3 preto</b>
<div>Descartado, <b class=gold>trava o lixo</b>: o próximo jogador tem que comprar do monte.</div></div>
<div style="left:90px;top:1222px;font-size:30px;color:#cfe3d8">Tranca-Bot, regra Clássica</div>""",
           "body{background:radial-gradient(circle at 50% 40%,#17664f,#0F4A3A 55%,#08291F)}")

    bot("09-conheca-zen", "04 - alternativo - senior", "ZEN", "Calma parceiro! A próxima carta pode mudar tudo!",
        "Ousado: procura sentido oculto em cada descarte.", "radial-gradient(circle at 50% 46%,#8ad8ca,#2f9a8c)", "#3b2410", 430, 940)


if __name__ == "__main__":
    main()
    for job in JOBS:
        job.result()
