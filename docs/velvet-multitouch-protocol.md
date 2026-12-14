# Velvet Multi-Touch Frame Protocol (`v1`)

## 1. Purpose
`Velvet Multi-Touch Frame v1` extends the Sunshine / Moonlight control stream with atomic, timestamped, sequenced multi-touch frames. It replaces fragmented per-finger `SS_TOUCH_PACKET` emission with full-frame contact snapshots while preserving complete backward compatibility with legacy hosts and clients.

## 2. Capability Negotiation
- **Host SDP (`a=x-ss-general.featureFlags`):** bit `0x00020000` (`LI_FF_VELVET_MULTI_TOUCH` / `platform_caps::velvet_multi_touch` / `velvet_multitouch::host_feature`).
  - Sunshine only advertises this bit when `config::input.native_pen_touch` is enabled and the Windows synthetic pointer APIs (`CreateSyntheticPointerDevice`, `InjectSyntheticPointerInput`, `DestroySyntheticPointerDevice`) are available.
- **Client SDP (`a=x-ml-general.featureFlags`):** bit `0x00020000` (`ML_FF_VELVET_MULTI_TOUCH`).
- **Fallback:** When the host does not advertise `0x00020000`, Moonlight automatically falls back to legacy per-contact `SS_TOUCH_PACKET` (`0x55000002`) via `LiSendTouchEvent()`.

## 3. Transport & Encryption
- Carried inside `IDX_INPUT_DATA` over the existing authenticated and AES-GCM encrypted ENet control stream (`ENC_CONTROL_V2` when negotiated) on channel `CTRL_CHANNEL_TOUCH` (`0x05`).
- Outer `NV_INPUT_HEADER` (8 bytes, packed):
  - `size`: `uint32_t` **big-endian** = byte length after the `size` field (`total_packet_bytes - 4`).
  - `magic`: `uint32_t` **little-endian** = `0x55000060` (`SS_TOUCH_FRAME_MAGIC`).
- ENet delivery flags:
  - `LI_TOUCH_FRAME_KIND_TRANSITION` (`0x02`) and `LI_TOUCH_FRAME_KIND_CANCEL_ALL` (`0x03`): `ENET_PACKET_FLAG_RELIABLE` (reliable and ordered, 1 frame per packet).
  - `LI_TOUCH_FRAME_KIND_MOVE` (`0x01`): `flags = 0` (unreliable sequenced on `CTRL_CHANNEL_TOUCH`, no head-of-line stalling). Up to 2 recent `MOVE` frames of the **same generation** are embedded before the current frame when they fit within `SS_TOUCH_FRAME_MAX_PACKET_SIZE` (`1024` bytes), enabling zero-RTT recovery after isolated UDP packet loss without artificial client wait timers.

## 4. Wire Format (Little-Endian Multi-Byte Payload Fields)
All structs below are `#pragma pack(push, 1)`. `netfloat` is a 4-byte IEEE-754 `float` in little-endian byte order.

### 4.1 `SS_TOUCH_FRAME_PACKET_HEADER` (4 bytes)
| Offset | Size | Field | Description |
|---|---:|---|---|
| 0 | 1 | `version` | Must be `1` (`SS_TOUCH_FRAME_VERSION`). |
| 1 | 1 | `frameCount` | Number of frames in packet: `1..3` (`1` for transitions/cancels). Ordered oldest to newest. |
| 2 | 2 | `flags` | Reserved, must be `0`. |

### 4.2 `SS_TOUCH_FRAME_HEADER` (16 bytes, repeated `frameCount` times)
| Offset | Size | Field | Description |
|---|---:|---|---|
| 0 | 1 | `kind` | `1` = `MOVE`, `2` = `TRANSITION`, `3` = `CANCEL_ALL`. |
| 1 | 1 | `contactCount` | `0` for `CANCEL_ALL`; `1..10` for `MOVE` or `TRANSITION`. |
| 2 | 2 | `reserved` | Must be `0`. |
| 4 | 4 | `sequence` | Strictly increasing per-session 32-bit sequence (starts at `1`). |
| 8 | 4 | `generation` | Contact lifecycle generation; incremented on every transition/cancel. |
| 12 | 4 | `timestampUs` | Client monotonic session-relative timestamp in microseconds (telemetry/ordering). |

### 4.3 `SS_TOUCH_FRAME_CONTACT` (28 bytes, repeated `contactCount` times per frame)
| Offset | Size | Field | Description |
|---|---:|---|---|
| 0 | 4 | `pointerId` | Stable Android pointer identifier. |
| 4 | 1 | `state` | State bits `0x01` DOWN, `0x02` MOVE, `0x04` UP, `0x08` CANCEL, `0x10` HOVER, `0x20` HOVER_LEAVE; optional metadata bits `0x40` HAS_PRESSURE, `0x80` HAS_AREA. |
| 5 | 1 | `reserved` | Must be `0`. |
| 6 | 2 | `rotation` | Degrees `0..359` or `0xFFFF` (`LI_ROT_UNKNOWN`). |
| 8 | 4 | `x` | Finite normalized float `[0.0, 1.0]`. |
| 12 | 4 | `y` | Finite normalized float `[0.0, 1.0]`. |
| 16 | 4 | `pressureOrDistance` | Finite normalized float `[0.0, 1.0]`. |
| 20 | 4 | `contactAreaMajor` | Finite normalized float `[0.0, 1.0]`. |
| 24 | 4 | `contactAreaMinor` | Finite normalized float `[0.0, 1.0]`. |

## 5. Limits & MTU Budget
- `SS_TOUCH_FRAME_MAX_CONTACTS = 10` (matches Windows `InjectSyntheticPointerInput` 10-contact touch device).
- `SS_TOUCH_FRAME_MAX_FRAMES_PER_PACKET = 3` (1 current `MOVE` + up to 2 recent `MOVE` frames).
- `SS_TOUCH_FRAME_MAX_PACKET_SIZE = 1024` bytes (`MAX_INPUT_PACKET_SIZE = 1088` to cover AES-GCM encryption headers).
- Worst-case 10-contact 3-frame packet: `8 + 4 + 3 * (16 + 10 * 28) = 900` bytes (`<= 1024`), remaining safely below typical `1200` byte UDP/ENet MTU after AES-GCM and ENet headers.

## 6. Host Validation, Ordering & Recovery Semantics
1. **Strict structural validation:** Host rejects any packet whose declared size mismatches exact frame/contact byte length, or has unsupported `version`, non-zero `flags`/`reserved`, invalid `kind`/`contactCount`, duplicate `pointerId` within a frame, non-finite or out-of-range `[0.0, 1.0]` floats, invalid `rotation` (`> 359 && != 0xFFFF`), multiple state bits set in `state`, or non-increasing `sequence` / mismatched `generation` within a multi-frame packet.
2. **Sequence & generation filtering:**
   - Frames with `sequence <= last_applied_sequence` (using wrap-safe signed comparison) are discarded as duplicates or stale.
   - `MOVE` frames whose `generation != current_generation` (or arriving when no touch generation is initialized) are discarded so delayed moves from an earlier gesture can never resurrect a released contact.
   - `MOVE` frames only update already-active contacts in the current generation; any unknown contact ID is ignored.
   - `TRANSITION` frames synchronize `current_generation = frame.generation` and apply `DOWN`, `MOVE`, `UP`, `CANCEL`, `HOVER`, and `HOVER_LEAVE` atomically in a single Windows `InjectSyntheticPointerInput` frame. If a contact releasing with `UP`/`CANCEL` moved to a new pixel coordinate, the host first submits an atomic `UPDATE` frame at that final coordinate before submitting the `UP`/`CANCEL` transition.
   - `CANCEL_ALL` increments/syncs generation and cancels all active contacts atomically.
3. **Bounded queue overload:** Host queues at most `64` touch-frame packets per session. On overload, oldest `MOVE`-only packets are evicted as whole units while `TRANSITION` and `CANCEL_ALL` packets are preserved.
4. **Windows clock rules:** `POINTER_INFO.dwTime` and `POINTER_INFO.PerformanceCount` remain `0` so Windows assigns coherent local input timestamps.
