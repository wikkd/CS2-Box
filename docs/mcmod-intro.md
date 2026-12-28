# CS2 Box — MC百科 模组介绍页

## 模组名称

主要名称：CS2 Box
次要名称：（不填）

## 作者

Reclizer（Original）、ChloePrime（This version）

## 模组元素

核心元素：魔改
杂项：道具、指令、生存

## 模组关系

前置：NeoForge / MinecraftForge / Fabric API（按平台，详见文末）

## 简介

CS2 Box 是 CsgoBox 在 NeoForge / MinecraftForge / Fabric 平台的移植增强版。

原版作者 Reclizer 将 CS2 风格的开箱机制带入 Minecraft。模组支持 **9 个平台**——NeoForge MC 1.21.1 / 26.1.2 / 26.2、MinecraftForge MC 1.18.2 / 1.20.1 / 26.1.2 / 26.2 与 Fabric MC 1.21.1 / 26.1.2，通过 `config/csbox/*.json` 文件自由配置箱子内容，无需重新编译。

功能：

- 5 档稀有度分级：consumer、industrial、mil_spec、restricted、classified，每级独立权重与边框色
- 5 种钥匙：铜、铁、金、钻石、下界合金（下界合金仅通过锻造台升级获得）
- 箱子配置通过 `config/csbox/*.json` 管理，支持 data component 与 NBT 标签；可选 `scope` 限定只在指定存档/服务器生效
- 生物掉落：可配置全局掉落率与实体独立掉落率；支持钓鱼（`fishing_rate`）与首次开启原版容器（`chest_rate`）额外掉落源
- Trade Up 升级合成：3×3 合成格内放置同档盖章物品（5 或 9 件）合成 1 件高一档物品
- 库存存储组件 `csgobox:weapon_crate`：集中存放箱子与终端机（全格合计 1000 件、同种无限叠、54 格分页 + 搜索 + 缩写计数，拆块掉落保留全部库存）；与武库拆解台同为石斧级采集（任意斧可加速，但仅石斧及以上正常掉落）
- 成就系统："全新的开始"（首次开箱）与隐藏挑战"导购"（累计开箱 200 次）；开箱统计接入原版统计屏
- `/csbox` 命令：help、info、reload、validate、give、upgrade、scope、nbt hand 等
- 服务端授权 RNG：中奖结果由服务端计算，客户端仅渲染动画
- 可视化开箱 GUI：物品拖拽预览、滚轮动画、稀有度对应边框色；检视屏支持 3D 预览、生物/人物模型与检视音频
- 批量开箱：Shift+右键进入批量开箱总览屏，流水式展示结果
- 终端机：五轮报价谈判式抽卡（服务端权威会话，随机磨损与武库点数惩罚）
- 军火商村民与武库拆解台：军火商交易/收购经济体系，拆解台可将带稀有度分级的物品拆解成武库点数
- KubeJS 事件兼容：开箱、终端、回收、掉落源与 Trade Up 事件钩子

前置：

- NeoForge 21.1.248+（1.21.1）/ 26.1.2.109（26.1.2）/ 26.2.0.59（26.2）
- MinecraftForge 47.4.22（1.20.1）/ 40.3.0（1.18.2）/ 64.1.0（26.1.2）/ 65.1.1（26.2）
- Fabric Loader 0.16.14 + Fabric API（1.21.1）/ Fabric Loader 0.20.1 + Fabric API（26.1.2）

## 下载

- GitHub：https://github.com/wikkd/CS2-Box
- MIT License，继承原版 CsgoBox 协议
