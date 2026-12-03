# NEORPG

리눅스용 2D 샌드박스 RPG. 구상은 [docs/CONCEPT.md](docs/CONCEPT.md).

필요: JDK 25

다른 컴퓨터나 클라우드에서는 `/opt/gradle/gradle-9.9.3/bin/gradle` 대신 `./gradlew`를 쓴다 (처음 한 번 Gradle과 라이브러리를 내려받는다). 월드 저장 파일(`worlds/`)은 저장소에 올리지 않는다.

```bash
/opt/gradle/gradle-9.9.3/bin/gradle :client:run
```

## 조작

| 키 | 동작 |
|---|---|
| WASD / 방향키 | 이동 |
| Shift | 발밑을 파고 한 층 내려가기 (사다리가 남는다) |
| Space | 한 층 올라가기 |
| 왼쪽 클릭 | 캐기 (나온 것은 인벤토리로) |
| 오른쪽 클릭 | 손에 든 블록 놓기 / 상자·작업대 사용 |
| 마우스 휠 / 1~0 | 핫바 칸 선택 |
| E | 인벤토리·제작 창 (Esc로도 닫힘) |
| C | 스킨 바꾸기 |
| Esc | 저장하고 종료 |

## 도구

| 도구 | 캘 수 있는 것 |
|---|---|
| 곡괭이 | 암반, 광석·마나 수정, 자갈길, 벽돌, 금속판, 룬, 톱니 블록 |
| 도끼 | 나무, 판자, 사다리 |
| 삽 | 잔디, 물(흙으로 메움) |
| 아무거나 (빈손·블록 포함, 검 제외) | 버섯 |
| 검 | 없음 (전투용) |

바위에 둘러싸인 광석은 돌로 보인다. 단단한 블록은 한쪽이 트여 있어야 캘 수 있으므로, 돌을 캐서 광석을 드러낸 다음 캔다.

Shift·Space로 단단한 곳을 뚫고 갈 때도 맞는 도구가 필요하다. 빈 공간과 사다리로는 그냥 이동한다.

## 인벤토리와 제작

처음에는 곡괭이·검·도끼·삽을 갖고 시작한다. 블록은 캐서 얻고, 놓으면 하나씩 줄어든다. 창에서는 칸을 클릭한 뒤 다른 칸을 클릭하면 옮기거나 맞바꾸고, 오른쪽 클릭은 핫바와 가방(상자가 열려 있으면 상자) 사이로 보낸다.

| 만드는 것 | 재료 | 작업대 |
|---|---|---|
| 판자 4 | 나무 1 | 필요 없음 |
| 작업대 | 판자 8 | 필요 없음 |
| 상자 | 판자 8 | 필요 |
| 자갈길 | 돌 1 | 필요 |
| 벽 2 | 돌 2, 흙 1 | 필요 |
| 돌벽돌 2 | 돌 2, 석탄 1 | 필요 |
| 금속판 2 | 철광석 2, 석탄 1 | 필요 |
| 톱니 블록 | 구리광석 3, 석탄 1 | 필요 |
| 룬 2 | 돌 2, 마나 수정 1 | 필요 |

작업대는 3~4칸 안에 있어야 한다. 비어 있지 않은 상자는 부술 수 없다.

## 월드와 서버

월드는 `worlds/<이름>/world.dat`에 저장된다 (30초마다, 종료할 때). 직전 저장본은 `world.dat.bak`. 예전 형식의 월드를 처음 열면 원본을 `world.dat.v1`로 남긴다.

```bash
/opt/gradle/gradle-9.9.3/bin/gradle :client:run --args=--world=myworld
```

전용 서버는 월드를 돌리고 저장만 한다. 접속은 M3부터.

```bash
/opt/gradle/gradle-9.9.3/bin/gradle :server:run
```

## 그래픽 바꾸기

게임은 `packs/core/textures/`를 읽는다. 이 파일들은 `art/source/`의 시트에서 만든다 (Python + Pillow).

```bash
python3 tools/slice_art.py
```

## 점검

빌드와 테스트:

```bash
/opt/gradle/gradle-9.9.3/bin/gradle build
```

창을 3초 띄워 자동 점검 (임시 월드 사용):

```bash
/opt/gradle/gradle-9.9.3/bin/gradle :client:run --args=--smoke
```

## 창이 안 열릴 때 (`GLX: Failed to create context`)

NVIDIA 드라이버를 업데이트한 뒤 재부팅하지 않으면 생길 수 있다. 재부팅이 우선이고, 임시로는 소프트웨어 렌더링(느림)으로 실행한다.

```bash
__GLX_VENDOR_LIBRARY_NAME=mesa LIBGL_ALWAYS_SOFTWARE=1 /opt/gradle/gradle-9.9.3/bin/gradle :client:run
```
