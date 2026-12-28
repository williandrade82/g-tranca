# Ficha de arte: Cientista (`CIENTISTA`)

Robô **Pixel** — "Eu já calculei essa jogada!" Regras e níveis em `definition.md` §14.5.
Convenções de arquivo, formato e checklist: [README.md](README.md).

## Descrição visual (vale para os 3 níveis)
- Jovem adulta, corpo esguio, curiosa e rápida de raciocínio.
- Cabelo curto, assimétrico, roxo-escuro com mechas brilhantes.
- Óculos e jaleco (obrigatórios em todas as poses); fones dourados e coroa na roupa ou na cabeça.
- **Cor dominante da pele:** violeta (~270-290° de matiz).

## Estilo de jogo (preferências; não mudam regra)
Defensiva: pensa em quem vem depois. Segura as cartas que ajudariam o adversário e só pega o lixo quando compensa. Ponto fraco: demora a montar o próprio jogo.

Intenção dos ajustes no `:ai` (`PlayStyle.DEFENSIVO`): muito mais peso em não alimentar o próximo adversário no descarte; um pouco menos de lixo e de pressa de bater.

## Nomes (reserva para os jogadores online; não são sorteados para os robôs)
Marina, Clara, Beatriz, Laura, Alice, Sofia, Helena, Luísa, Cecília, Manuela

## Níveis (mesmo desenho-base, sinais de experiência crescentes)
- Iniciante: óculos redondos finos, jaleco liso, pequeno pin de coroa; 1 estrela.
- Maduro: visor azul lateral, jaleco com borda dourada, broche redondo e canetas; 2 estrelas.
- Sênior: óculos dourados retangulares, circuitos bordados em ouro, coroa na cabeça; 3 estrelas.

## Poses (4 por nível; arquivo `char_cientista_<nivel>_<pose>.webp`)
| Pose | Descrição | Animação cíclica (2 a 4 s, procedural no app) |
|---|---|---|
| `apresentacao` | adjusting her glasses with one finger, clever half-smile, other hand open as if explaining | respiração/flutuação suave + brilho |
| `vencedor` | both fists raised, eyes closed, big joyful laugh | saltinho e confete |
| `perdedor` | head lowered, sad, glasses slipping down her nose, one hand on her head | cabeça balançando devagar, gota/nuvem |
| `pensador` | finger on chin, looking up to the side, closed mouth | respiração lenta e pontos de pensamento |

## Prompt-base (inglês, para o gerador de imagens)
> Semi-realistic 3D robot character, a young adult female robot scientist, slim build, vivid violet metallic skin, short asymmetrical dark purple hair, luminous-lens glasses, a white lab coat with gold trim. Golden round headphones, visible robotic seams, confident and fully clothed. Transparent background, studio three-point lighting with warm key light and soft rim light, premium mobile game character, high detail.

Para cada arquivo, acrescente ao prompt-base o nível (ver "Níveis") e a pose (ver "Poses").
