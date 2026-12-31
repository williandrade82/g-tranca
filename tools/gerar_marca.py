"""Gera, a partir de docs/marca/, o logo, o icone e os favicons do site e do console (Pillow).

Uso: py -3 tools/gerar_marca.py
"""
from pathlib import Path

from PIL import Image, ImageDraw

RAIZ = Path(__file__).resolve().parent.parent
SITE = RAIZ / "online/site/public"
CONSOLE = RAIZ / "online/admin-web/public"

# So a cabeca do robo no logo (sem o "F" nem a faixa): o icone inteiro nao se le em 16 a 48 px.
# Coordenadas dentro do logo ja recortado (o que `abrir` devolve).
CABECA = [(0, 0), (738, 0), (738, 205), (722, 240), (682, 282), (697, 330), (706, 400), (703, 455), (690, 500),
          (674, 528), (640, 548), (585, 590), (520, 618), (430, 648), (0, 648)]


def abrir(nome: str) -> Image.Image:
    """Abre o original sem os pixels quase transparentes que sobraram do recorte em volta do desenho."""
    im = Image.open(RAIZ / "docs/marca" / nome).convert("RGBA")
    im.putalpha(im.getchannel("A").point(lambda a: 0 if a < 32 else a))
    return im.crop(im.getchannel("A").getbbox())


def quadrado(im: Image.Image, lado: int, fundo=(0, 0, 0, 0), margem=0.0) -> Image.Image:
    util = round(lado * (1 - 2 * margem))
    escala = util / max(im.size)
    im = im.resize((round(im.width * escala), round(im.height * escala)), Image.LANCZOS)
    tela = Image.new("RGBA", (lado, lado), fundo)
    tela.alpha_composite(im, ((lado - im.width) // 2, (lado - im.height) // 2))
    return tela


def favicon(logo: Image.Image) -> Image.Image:
    mascara = Image.new("L", logo.size)
    ImageDraw.Draw(mascara).polygon(CABECA, fill=255)
    cabeca = Image.composite(logo, Image.new("RGBA", logo.size), mascara)
    cabeca = cabeca.crop(cabeca.getchannel("A").getbbox())
    disco = Image.new("RGBA", (1024, 1024))
    ImageDraw.Draw(disco).ellipse((8, 8, 1015, 1015), fill="#102a5c", outline="#f5c542", width=56)
    disco.alpha_composite(quadrado(cabeca, 1024, margem=0.13))
    return disco


def main() -> None:
    logo, icone = abrir("logo-funny-and-play.png"), abrir("icone-funny-and-play.png")
    fav = favicon(logo)
    for destino in (SITE, CONSOLE):
        img = destino / "img"
        img.mkdir(parents=True, exist_ok=True)
        logo.resize((960, round(logo.height * 960 / logo.width)), Image.LANCZOS).save(img / "logo.webp", quality=88)
        quadrado(icone, 512).save(img / "icone.webp", quality=88)
        fav.resize((192, 192), Image.LANCZOS).save(img / "favicon-192.png", optimize=True)
        fav.save(destino / "favicon.ico", sizes=[(16, 16), (32, 32), (48, 48)])
        # O iPhone pinta de preto o que e transparente: aqui o icone vai sobre o azul-noite.
        quadrado(icone, 180, fundo=(8, 22, 52, 255), margem=0.04).convert("RGB").save(img / "apple-touch-icon.png", optimize=True)


if __name__ == "__main__":
    main()
