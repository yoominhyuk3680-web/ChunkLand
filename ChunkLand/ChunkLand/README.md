# ChunkLand (청크 땅 구매 / 판매 / 경매 플러그인)

- 대상 서버: **Paper 26.3** (Minecraft 26.3) / **Java 25**
- 화폐: 다이아몬드 only

## 빌드 방법
### A) GitHub Actions (설치 없이, 추천)
1. 이 폴더 전체를 새 GitHub 저장소에 올립니다.
2. 저장소의 **Actions** 탭 → `Build ChunkLand` 실행이 끝나면 Artifacts 에서 `ChunkLand` 다운로드 → `ChunkLand.jar`

### B) 내 PC에서
JDK 25 + Maven 설치 후 이 폴더에서 `mvn package` → `target/ChunkLand.jar`

## 위아더호스트(WeAreHost) 설치
1. 서버 Java 버전을 25로, 서버 소프트웨어를 Paper(26.3)로 설정
2. `ChunkLand.jar` 를 `plugins` 폴더에 업로드 후 서버 재시작
3. `plugins/ChunkLand/config.yml` 에서 가격/경매 시간 등 수정 가능 (수정 후 재시작)

## 명령어
| 명령어 | 설명 |
|---|---|
| `/땅구매` | 서 있는 청크를 다이아 10개로 구매 |
| `/이름변경 청크#1 나의 집` | 땅 이름 변경 (같은 이름의 연결 청크는 입장 타이틀 생략) |
| `/이름변경 현재 새이름` | 지금 서 있는 청크만 이름 변경 |
| `/판매 청크#1 다이아 20개` | 같은 이름의 땅 전체를 판매 (채팅 [구매하기] 클릭) |
| `/판매취소 [이름]` | 내 판매 취소 |
| `/경매 청크#1 다이아 5개` | 시작가 5개로 경매 시작 (5분) |
| `/경매참여 다이아 1개` | 현재 최고가에 1개를 더해 입찰 |
| `/경매취소` | 입찰자 없는 내 경매 취소 |
| `/내땅` | 내 땅 목록 |
| `/땅관리 해제` | (OP) 서 있는 청크 소유권 해제 |

영문 별칭: buychunk, renamechunk, sellchunk, cancelsale, auction, bid, cancelauction, mychunks

## 참고
- OP(관리자)는 `chunkland.bypass` 권한으로 보호를 무시합니다. **보호 테스트는 OP가 아닌 계정으로** 하세요.
- 데이터는 `plugins/ChunkLand/data.yml` 에 저장됩니다. (백업 추천)
