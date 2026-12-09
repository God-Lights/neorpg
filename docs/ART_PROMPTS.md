# GPT 이미지 생성 프롬프트 (NEORPG 새 그래픽)

각 프롬프트를 **따로** 붙여넣어 시트 한 장씩 만든다. 영어 프롬프트가 결과가 더 안정적이다.
만든 시트는 `art/source/`에 넣고 알려주면 `tools/slice_art.py`를 새 시트에 맞춰 고친다.

## 먼저 알아둘 것

- **지금 게임에 없는 것: 걷기·휘두르기 애니메이션 프레임.** 지금은 정지 그림 4방향(앞·옆·뒤)에 위아래 흔들림만 있다. 프레임 시트를 받으면 슬라이서와 렌더러를 고친다.
- **아이템 들기가 부자연스러운 이유:** 손에 도구 그림을 겹쳐 그리기 때문이다. 해결책은 (1) 캐릭터가 **물건을 쥘 수 있는 손 모양**으로 그려지고, (2) 도구마다 **손잡이 위치를 같은 곳**에 두는 것이다. 아래 프롬프트에 반영했다.
- 지난번에 잘 된 조건: **단색 어두운 배경, 칸마다 하나, 서로 겹치지 않기, 워터마크 없는 구석, 캐릭터는 아무것도 들지 않기.**
- 각 프롬프트의 `[공통 문구 A]` 또는 `[공통 문구 B]` 자리에는 바로 아래 "공통 문구 두 가지"의 해당 글을 **그대로 붙여 넣는다.**
- 한 장에 한 종류만. 너무 많이 넣으면 뭉개진다. **칸이 정사각형이 되도록** 시트마다 **가로세로 비율**을 정해 두었다(캐릭터는 세로로 긴 2:3). 생성기가 지원하는 크기 중 그 비율에 가까운 것을 고른다. 칸이 직사각형이 되면 캐릭터가 눌려 보인다.

## 공통 문구 두 가지

**A. 스프라이트용** (캐릭터, 도구, 아이템, 세워 두는 물건, 몹)

```
Pixel art game asset sheet for a top-down 2D sandbox RPG with a fantasy + steampunk/technology mood
(brass gears, glowing cyan mana crystals, leather, steel, mossy stone). Crisp hand-placed pixels,
limited palette, dark 1px outlines, light coming from the upper left, soft consistent shading.
NO anti-aliasing blur, NO gradients, NO painterly look, NO text, NO labels, NO watermark or logo
anywhere. Flat solid dark slate-blue background (#23262d).
The sheet is a regular grid of EQUAL SQUARE cells separated by thin dark grid lines. Each subject sits
alone in its cell, centered, with a margin of empty background around it, never touching the cell
edges or neighbouring cells. Count the cells and make exactly the number requested.
Every "pixel" of the art is a clean square block of the same size across the whole sheet (about 4x4
image pixels), with no soft edges, no JPEG-like noise and no dithering. Within a sheet use the same
scale for every subject. Characters and creatures stand with their feet on the same horizontal line
in every cell of a row. Use one shared palette of at most 24 colours for the whole sheet.
```

**B. 타일용** (바닥과 벽 텍스처)

```
Pixel art seamless tileable textures for a top-down 2D game with a fantasy + steampunk mood.
Crisp hand-placed pixels, limited palette, light from the upper left, NO anti-aliasing blur, NO
gradients, NO text, NO labels, NO watermark. The sheet is a regular grid of EQUAL SQUARE cells
separated by 4px dark lines. Each texture fills its WHOLE cell edge to edge: NO border, NO frame, NO
drop shadow, NO background showing, and it tiles seamlessly with itself on all four sides (the left
edge continues into the right edge, the top into the bottom). Subtle variation only, no single large
focal feature. Count the cells and make exactly the number requested.
Every "pixel" is a clean square block of the same size (about 4x4 image pixels), no soft edges, no noise.
Use one shared palette of at most 24 colours for the whole sheet.
```

## 1. 캐릭터 (걷기 애니메이션 포함)

스킨 4종: explorer(고글 쓴 탐험가), knight(금장 철갑 기사), mage(후드 마법사), ranger(황동 배낭 레인저).
**스킨 하나당 시트 한 장**으로 만드는 것을 추천한다 (일관성이 훨씬 좋다).

```
[공통 문구 A]
Image aspect ratio 2:3 (portrait).
Character sprite sheet of ONE chibi adventurer: a goggles-wearing explorer with brown hair, teal-lensed
brass goggles on the forehead, grey-green scarf, brown leather vest, tan sleeves, brown gloves and boots.
Proportions: big head, small body, about 3 heads tall, same size in every cell.
Grid: 4 columns x 6 rows of equal cells.
Columns = facing direction, left to right: FRONT (facing the viewer), SIDE facing RIGHT, SIDE facing LEFT, BACK.
Rows = animation, top to bottom (exactly 6 rows):
 row 1: idle (standing, relaxed),
 row 2: walk frame 1 (left foot forward, arms swinging opposite),
 row 3: walk frame 2 (feet together mid-step, body slightly raised),
 row 4: walk frame 3 (right foot forward, arms swinging opposite),
 row 5: walk frame 4 (feet together, body slightly lowered)  -> rows 2-5 loop as a smooth 4-frame walk cycle,
 row 6: swing / mining action (both arms raised and swinging forward and down, 1 frame).
IMPORTANT for holding items: the character holds NOTHING. The RIGHT hand (the hand on the viewer's
left in the front view, the near hand in side views) is drawn as a relaxed closed fist with the thumb
over the fingers, as if gripping an invisible handle, wrist angled slightly forward. The feet stay on
the same baseline in every cell and the body stays centered so the frames line up exactly.
No weapons, no tools, no backpack extras that stick out of the silhouette.
```

다른 스킨은 같은 프롬프트에서 인물 묘사 한 줄만 바꾼다:
- knight: `a knight in grey steel plate armor with a gold-trimmed helmet with a dark visor slit and a gold crest, brown boots, a short dark cape. No sword.`
- mage: `a hooded mage in a dark navy robe with gold trim, a cyan gem brooch, face hidden in the hood's shadow, brown gloves and boots. No staff.`
- ranger: `a ranger in an olive-green tunic with gold shoulder plates, a brass steampunk backpack with pipes and gears, dark scarf, brown boots. No crossbow, no bow.`

## 2. 도구와 손에 드는 물건 (같은 손잡이 위치)

```
[공통 문구 A]
Image aspect ratio 1:1 (square).
Tool sheet. 4 columns x 4 rows. Rows: pickaxe, sword, axe, shovel.
Columns: (1) held diagonally pointing UP-RIGHT, (2) the same tool pointing UP-LEFT (mirror image),
(3) held UPRIGHT pointing straight up, (4) a flat icon version for an inventory slot, drawn large and centered.
The tool's HANDLE GRIP POINT (where a hand holds it, about one third up from the bottom of the handle)
is always located exactly at the bottom-center of the cell in columns 1-3, and the handle's bottom end
sticks out a little below that point. All tools are the same length. Materials: dark wood handles with
brass bands, steel heads, the sword has a glowing cyan runed blade and a brass crossguard.
```

양손으로 드는 큰 물건이나 블록·음식은 **손 위치에 작게(약 0.4칸)** 그려지므로 별도 시트가 필요 없다. 다만 아래 3번 아이템은 손에 쥐었을 때도 읽히도록 **윤곽이 굵고 단순**해야 한다.

## 3. 아이템 아이콘 (인벤토리·핫바·바닥·손)

15개씩 두 장으로 나눈다.

```
[공통 문구 A]
Image aspect ratio 1:1 (square). 4 columns x 4 rows = 16 cells.
Inventory item icons, one item per cell, drawn large (filling about 70% of the cell), with a thick
dark outline so it still reads when shrunk to 16x16 pixels.
Items, left to right and top to bottom: leaves (a small bunch of green leaves), wheat (golden ears),
apple, loaf of bread, raw meat (red steak with a bone), cooked meat (browned, with a bone), bowl of bone
broth, empty glass bottle with a cork, bottle of murky brown dirty water, bottle of clear blue clean water,
bottle of glowing cyan pure water, animal hide (tan leather piece), green slime gel blob, white bone,
log of wood. The 16th cell stays empty.
```

```
[공통 문구 A]
Image aspect ratio 1:1 (square). 4 columns x 4 rows = 16 cells.
Inventory item icons, one item per cell, drawn large (filling about 70% of the cell), with a thick
dark outline so it still reads when shrunk to 16x16 pixels.
Items, left to right and top to bottom: coal lump, copper ore chunk, iron ore chunk, glowing cyan mana
crystal cluster, small glowing teal-capped mushroom, wooden planks (stack of 3), cobblestone,
stone brick, metal plate, rune stone tile with a glowing cyan rune, brass gear block, dirt clod,
workbench, chest, campfire. The 16th cell stays empty.
```

## 4. 블록 타일 (이어붙여도 티 안 나게)

타일은 세 장으로 나눈다. 모두 정사각형(1:1) 4×4 칸이고, **한 줄이 한 종류**다: 1~3열은 서로 다른 변형 3개, 4열은 비워 둔다.

```
[공통 문구 B]
Image aspect ratio 1:1 (square). 4 columns x 4 rows = 16 cells. Each ROW is one material. In each row,
columns 1-3 are three DIFFERENT variants of that material (so repeats are hard to notice) and column 4
is left as plain flat background.
Rows, top to bottom: grass; dirt with small pebbles; cobblestone path; horizontal wooden planks.
```

```
[공통 문구 B]
Image aspect ratio 1:1 (square). 4 columns x 4 rows = 16 cells. Each ROW is one material. In each row,
columns 1-3 are three DIFFERENT variants of that material (so repeats are hard to notice) and column 4
is left as plain flat background.
Rows, top to bottom: tan brick wall; grey stone brick wall; riveted metal plate; dark cracked cave rock (underground stone).
```

```
[공통 문구 B]
Image aspect ratio 1:1 (square). 4 columns x 4 rows = 16 cells.
Row 1: glowing blue water surface, 4 different tileable variants.
Row 2: floor of runic cyan glyph tiles, 3 different variants, column 4 plain background.
Rows 3 and 4: the water again as 8 animation frames of a gentle ripple, frames 1-4 in row 3 and frames 5-8 in
row 4; each frame tileable, and frame 8 flows back into frame 1 as a smooth loop.
```

## 5. 세워 두는 것들 (투명하게 오려낼 것)

나무, 광석, 가구는 바닥 위에 서 있는 물체라서 **배경이 단색이어야 오려내기 쉽다**.

```
[공통 문구 A]
Image aspect ratio 1:1 (square). 4 columns x 4 rows = 16 cells.
Standing objects for a top-down game, each seen slightly from the front, base on the ground, with a
soft dark contact shadow directly under it. One object per cell, same scale family
(a tree is about 2 tiles tall, furniture about 1 tile, ores about 1 tile).
Objects, left to right and top to bottom: pine tree, pine tree (different shape), young pine tree,
bushy pine tree; coal ore in rock, copper ore in rock, iron ore in rock, mana crystal cluster in rock;
workbench with tools, closed wooden chest, open wooden chest, campfire with flames;
leaf-filtered water purifier (wooden frame with leaves and a drip basin), advanced steampunk purifier
(brass pipes, glowing cyan chamber), wheat plants, glowing teal mushrooms.
```

## 6. 몹 (걷기 포함)

몹마다 한 장.

```
[공통 문구 A]
Image aspect ratio 1:1 (square).
Creature sprite sheet of ONE creature: a stocky brown wild boar with small tusks and a pink snout.
4 columns x 4 rows = 16 cells. Columns = facing: FRONT, SIDE facing RIGHT, SIDE facing LEFT, BACK.
Rows = frames 1 to 4 of a smooth looping walk cycle (frame 1 is also the standing pose; frame 4 flows
back into frame 1). Feet on the same baseline in every cell, body centered, same size in every cell.
```

- slime: `a bouncing green slime with a glossy highlight and two dot eyes`; 걷기 대신 `squash and stretch hop`, 4프레임.
- skeleton: `a skeleton with a cracked skull, glowing dark red eye sockets and tattered brass-buckled belt`, 걷기 4프레임. 도구·무기 없음.

## 7. 효과·UI (선택)

```
[공통 문구 A]
Image aspect ratio 1:1 (square). 4 columns x 2 rows, 5 cells used.
Effects strip: block-breaking crack overlay in 5 progressive stages (a few thin cracks growing to many),
black cracks on a transparent-looking flat background, each stage in its own square cell.
```

HUD 아이콘: `heart, drumstick, water drop, each in 3 states: full, half, empty, pixel art, thick outline`.

## 받은 뒤에

1. 시트를 `art/source/`에 저장한다 (파일 이름은 자유).
2. 어떤 시트가 무엇인지 알려준다.
3. **후처리 도구를 한 번 돌린다.** 게임이 실행될 때가 아니라 사람이 손으로, 시트를 받을 때만 한 번 돌린다. 게임은 그 결과 PNG만 읽는다.

   ```bash
   python3 tools/process_sheet.py character art/source/hero_v2.webp --cols 4 --rows 6 --out art/processed/hero
   python3 tools/process_sheet.py tools art/source/tools_v2.webp --cols 4 --rows 4 --out art/processed/tools
   python3 tools/process_sheet.py items art/source/items_a.webp --cols 4 --rows 4 --out art/processed/items_a
   ```

   칸 찾기, 배경 지우기, 한 배율로 줄이기, 발과 몸통 위치 맞추기, 한 팔레트로 색 줄이기를 하고, 각 `out` 폴더에 `preview.png`(확대 미리보기)를 만든다. 도구 시트는 손잡이 위치가 든 `tools.properties`도 만든다. 캐릭터 시트의 왼쪽 모습은 오른쪽을 뒤집어 만든다.
4. 애니메이션 프레임을 쓰도록 렌더러를 고친다.
5. 마음에 안 드는 칸이 있으면 그 칸만 다시 만들어 받아도 된다 (한 칸만 새로 요청 → 같은 칸 위치에 붙여넣기).

## 생성이 잘 안 될 때

- 칸 배치가 흐트러지면: `exactly 4 columns and 6 rows, 24 cells in total, count them` 을 추가한다.
- 캐릭터가 도구를 들고 나오면: `Both hands are EMPTY. No objects in the hands.` 를 문장 끝에 반복한다.
- 프레임마다 키가 달라지면: 한 번에 6행을 요청하지 말고, 행 하나(4칸)씩 요청해 같은 캐릭터를 참조 이미지로 올린다.
- 도트가 뭉개지면: `64x64 pixel art per cell, nearest-neighbour, no smoothing, large crisp pixels` 를 추가한다.
