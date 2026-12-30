# 像素模型

`models/` 存放 MonoKit 全部灯具和桁架的 `.bbmodel` 模型与 Atlas 贴图。导出脚本会生成客户端几何数据、贴图与镜片参数，供方块放置和物品渲染共用。

| 方块 ID | 模型目录 | 原始单位到方块单位 | 发光点 |
| --- | --- | --- | --- |
| `monokit:profile` | `Profile_Pixel` | 1/72 | 1 |
| `monokit:laser` | `Laser_Pixel` | 1/40 | 1 |
| `monokit:q7` | `Q7_Pixel` | 1/64 | 1 |
| `monokit:line` | `Line_Pixel` | 1/136 | 16 |
| `monokit:truss` | `Truss_Horizontal_Pixel` | 1/108 | 0 |
| `monokit:truss_vertical` | `Truss_Vertical_Pixel` | 1/108 | 0 |
| `monokit:short_speaker` | `Short_Speaker_Pixel` | 1/35 | 0 |
| `monokit:long_speaker` | `Long_Speaker_Pixel` | 1/35 | 0 |
| `monokit:stack_speaker` | `Stack_Speaker_Pixel` | 1/32 | 0 |
| `monokit:sub_speaker` | `Sub_Speaker_Pixel` | 1/32 | 0 |
| `monokit:speaker` | `Speaker_Pixel` | 1/32 | 0 |
| `monokit:mic_stand` | `Mic_Stand_Pixel` | 1/32 | 0 |
| `monokit:handheld_mic` | `Handheld_Mic_Pixel` | 1/32 | 0 |

## 导出资源

在仓库根目录用 Python 3 运行：

```powershell
python scripts/import-models.py
```

如需从外部目录导入并覆盖 `.bbmodel` 和贴图，传入 `--source`：

```powershell
python scripts/import-models.py --source '<source-dir>'
```

导出结果会写入：
- `src/client/resources/assets/monokit/pixel/`
- `src/client/resources/assets/monokit/textures/fixture/`
- `src/common/resources/monokit-optics.json`

导出完成后重新构建客户端 Jar 即可生效。