/* CS2-Box box editor — i18n dictionary (zh / en).
 * Keys are used via CSBI18N.t('a.b.c', {vars}). */
window.CSBI18N = (function () {
  'use strict';

  const dicts = {
    zh: {
      'app.title': 'CS2-Box 宝箱配置编辑器',
      'app.titlePrices': 'CS2-Box 宝箱价格表配置',
      'app.subtitle': '可视化创建 config/csbox 下的宝箱 / 终端机与统一价格表',
      'app.lang': '语言',
      'app.version': '游戏版本',
      'app.new': '新建',
      'app.import': '导入',
      'app.example': '示例',
      'app.tutorial': '教程',
      'app.tutorialTitle': '打开在线配置教程',
      'app.aiPrompt': 'AI 提示词',
      'app.aiPromptTitle': '复制一段提示词，发给任意 AI 助手帮你写箱子配置',
      'app.undo': '↶ 撤销',
      'app.redo': '↷ 重做',
      'app.share': '分享链接',
      'app.shareWs': '分享全部',
      'app.shareWsTitle': '把整个工作区（全部草稿）编码成一条分享链接',
      'app.applyGame': '应用到游戏',
      'app.applyGameTitle': '把全部草稿写回游戏的 config/csbox 文件夹（需选择该文件夹，仅 Chrome/Edge 等内核浏览器可用）',
      'app.applyUnsupported': '当前浏览器不支持直接写文件（需要 File System Access API，Chrome / Edge 等），请用「下载」+ 手动放文件',
      'app.readGame': '从游戏读取',
      'app.readGameTitle': '从游戏的 config/csbox 文件夹读取全部箱子和 _prices.json 并导入工作区（与「应用到游戏」一样仅 Chrome/Edge 等内核浏览器可用）',
      'app.readFailed': '读取文件夹失败，请重试或改用「导入」',
      'app.applyEmpty': '工作区没有草稿可写入',
      'app.applyFailed': '写入文件失败（文件夹可能没有写权限），请重试或改用「下载」',
      'app.applyDone': '已写回 {n} 个箱子文件',
      'app.applyPrices': '已合并写入 _prices.json',
      'app.applyConflicts': '有 {n} 个草稿文件名冲突，已自动重命名',
      'app.applyReload': '回游戏输入 /csbox reload 生效',
      'app.advanced': '高级',
      'app.navBox': '箱子配置',
      'app.navPrices': '价格表',
      'files.title': '文件',
      'files.add': '新建草稿',
      'files.cancel': '取消',
      'files.rename': '重命名（箱子 id）',
      'files.dup': '复制草稿',
      'files.del': '删除草稿',
      'files.empty': '暂无草稿',
      'files.renameTitle': '重命名草稿',
      'files.renameHint': '新的箱子 id（即导出的文件名，仅小写字母、数字、_ . / -）',
      'files.renameDo': '重命名',
      'files.deleteTitle': '删除草稿',
      'files.deleteHint': '确定删除「{name}」？该操作不可撤销。',
      'files.deleteDo': '删除',
      'files.slotTitle': '来自游戏 ({name})',
      'time.justNow': '刚刚',
      'time.minAgo': '{n} 分钟前',
      'time.hourAgo': '{n} 小时前',
      'time.dayAgo': '{n} 天前',
      'app.theme': '切换浅色 / 深色主题',
      'view.sim': '模拟开箱',
      'sim.title': '模拟开箱',
      'sim.run1': '开 1 次',
      'sim.run10': '×10',
      'sim.run100': '×100',
      'sim.reset': '清零',
      'sim.count': '累计开箱',
      'sim.stale': '配置已修改，以下统计基于修改前的配置',
      'sim.result': '本次开出',
      'sim.grade': '档位',
      'sim.item': '物品',
      'sim.hits': '命中',
      'sim.actual': '实际',
      'sim.theory': '理论',
      'sim.empty': '奖池为空（random 全 0 或所有档位无物品），无法模拟',
      'sim.intro': '点击「开 1 次」观看开箱动画，或批量模拟 10 / 100 次查看命中分布。统计与游戏端同一套概率口径。',
      'sim.noHits': '尚未命中该档位',
      'ev.column': '期望价值',
      'ev.total': '单次开箱内容期望',
      'ev.recycle': '拆解回收参考（约 90%）',
      'ev.rangeTitle': '范围价 {min}–{max}，期望按中点 {mid} 计',
      'app.foot': '拆解台：表价 ×90%（向上取整）回收；未定价物品不可拆解（0）。生成的文件放入 config/csbox/ 后 /csbox reload 生效。',

      'meta.title': '基本信息',
      'meta.fileName': '文件名（箱子 id）',
      'meta.fileNameHelp': '就是箱子 id：仅小写字母、数字、_ . / -',
      'meta.name': '显示名称',
      'meta.nameHelp': '可以带 #RRGGBB 颜色前缀，如 #FF5555 名字',
      'meta.nameColor': '名称颜色：选择后自动写入 #RRGGBB 前缀',
      'meta.type': '类型',
      'meta.type.csbox': '普通宝箱 (csbox)',
      'meta.type.terminal': '终端机 (terminal)',
      'meta.key': '钥匙物品',
      'meta.keyHelp': 'minecraft:air = 免钥匙；终端机禁止此字段',
      'meta.drop': '实体掉落概率',
      'meta.dropHelp': '0.0–1.0，留空用默认',
      'meta.icon': '图标',
      'meta.iconHelp': '整数=CustomModelData；ns:path=item-model id（26.x 直接渲染）',
      'meta.iconAdvancedHelp': '自定义贴图（icon）：整数 = CustomModelData（全平台可用，需资源包给 csgobox:csgo_box 模型加 custom_model_data 覆盖）；ns:path = 物品模型 id（如 minecraft:ender_chest，仅 26.x 直接渲染）',
      'meta.iconHiddenHint': '该箱子已配置自定义图标（icon 字段）。开启顶部「高级」开关可查看与修改。',
      'icon.preset': '常用图标',
      'icon.presetPh': '快捷选择…',
      'icon.placeholder': '整数 或 minecraft:ender_chest',
      'icon.itemModelOk': '当前版本支持 ns:path 模型 id，选择后直接渲染。',
      'icon.itemModelNo': '当前版本（1.21.1 / 1.20.1）不支持 ns:path 模型 id——只认整数 CustomModelData，填 id 会被忽略并回退默认外观。',
      'meta.enabled': '启用该箱子（v2.0.1）',
      'meta.requires': '所需模组',
      'meta.requiresHelp': '所需模组 id，逗号分隔；任一缺失该箱子会跳过并报错（v2.0.1）',

      'drop.title': '掉落与等级权重',
      'drop.entity': '掉落实体',
      'drop.entityAdd': '添加实体',
      'drop.entityDel': '删除实体',
      'drop.entityEmpty': '未配置掉落实体（开箱不掉落生物实体）',
      'drop.entityId': '实体 ID',
      'drop.entityRate': '掉落率（可空）',
      'drop.random': '等级权重（grade1 消费级 → grade5 保密级）',
      'drop.randomHelp': '留空或用 0 表示默认；>10000 会被钳制',
      'drop.randomCustomNote': '自定义档位模式：各档位权重在奖池的档位卡片内设置（random 五档权重已停用）',
      'drop.entityIdHelp': '实体 ID，如 minecraft:zombie；支持任意模组实体',
      'drop.entityRateHelp': '掉率 0.0–1.0；留空 = 默认掉率',

      'term.title': '终端机参数（v2.0.1，仅终端机）',
      'term.discount': '售价折扣（如 0.2 = 8 折）',
      'term.stock': '库存上限（-1 = 无限）',
      'term.maxPer': '每人开箱上限（-1 = 无限）',
      'term.cooldown': '开箱冷却（秒，0 = 无）',
      'term.permission': '权限节点（默认放行）',
      'term.discountHelp': '售价折扣 0.0–1.0，如 0.2 = 打八折；留空 = 无折扣',
      'term.stockHelp': '库存上限，-1 = 无限',
      'term.maxPerHelp': '每人开箱上限，-1 = 不限',
      'term.cooldownHelp': '开箱冷却（秒），0 = 无冷却',
      'term.permissionHelp': '权限节点，如 csgobox.open；留空 = 默认放行',

      'gp.title': '玩法扩展（v2.0.4）',
      'gp.pityTitle': '保底（pity）',
      'gp.pityGrade': '保底档位（留空 = 无保底）',
      'gp.pityGradeHelp': '目标档：legacy 五档 id（consumer/industrial/mil_spec/restricted/classified）或自定义 grades 的档位 id；两项都填才生效',
      'gp.pityEvery': '保底间隔（次）',
      'gp.pityEveryHelp': '连续 every-1 次低于保底档后，下一次强制掉落保底档或更高；≥ 2',
      'gp.pityFirst': '首开必出（pity.first_open）',
      'gp.pityFirstHelp': '开启后该玩家的第一次开箱必定不低于保底档（配合上方档位与间隔）',
      'gp.togglesTitle': '开关',
      'gp.hideOdds': '隐藏概率行（hide_odds）',
      'gp.hideOddsHelp': '开启后箱子物品的 tooltip 不显示各档概率行',
      'gp.allowBulk': '允许批量开箱（allow_bulk）',
      'gp.allowBulkHelp': '关闭后 Shift+右键批量开箱对该箱不可用（默认允许）',
      'gp.keys': '额外钥匙（keys，逗号分隔）',
      'gp.keysHelp': '多钥匙 any-of：除主钥匙外，持有任一列出的钥匙也可开箱（最多 8 把）',
      'gp.ruleTitle': '规则参数',
      'gp.wearMin': '磨损区间（wear）',
      'gp.wearHelp': '掉落物品磨损随机区间 [min, max]，各 0.0–1.0；留空用 0 / 1；max < min 时按 min 收敛',
      'gp.bonusChance': '单开奖励（bonus.chance）',
      'gp.bonusHelp': '每次开箱以该概率触发奖励：翻倍 = 双倍掉落；再开一箱 = 额外掉一个同款箱子；0 = 关闭',
      'gp.bonusDouble': '翻倍',
      'gp.bonusBox': '再开一箱',
      'gp.announce': '全服播报阈值（announce_above）',
      'gp.announceHelp': '掉落达到该档位及以上时全服播报：填档位 id（如 classified）或档位序号（1 = 最低档）；留空 = 关闭',
      'gp.openCost': '开箱费用（open_cost）',
      'gp.openCostHelp': '每次开箱额外扣减的武库点数（≥ 0，0 = 不扣）',
      'gp.fishing': '钓鱼掉率（fishing_rate）',
      'gp.fishingHelp': '收竿时额外获得该箱子的概率（0.0–1.0；留空或 0 = 不启用）；受全服掉率倍率影响',
      'gp.availableFrom': '生效起（available_from）',
      'gp.availableUntil': '生效止（available_until）',
      'gp.availableHelp': 'ISO-8601 时间窗，必须带时区（Z 或 ±HH:MM），如 2026-12-24T00:00:00+08:00；窗外开箱被拒绝',
      'gp.sound': '开箱音效（sound）',
      'gp.soundHelp': '自定义开箱音效注册 id；无效 id 播放默认音',
      'gp.upTarget': '升级目标箱（upgrade.target）',
      'gp.upTargetHelp': '/csbox upgrade 的目标箱子 id（另一个配置文件名）；留空 = 不可升级',
      'gp.upConsume': '升级消耗数量（upgrade.consume）',
      'gp.upConsumeHelp': '升级一次消耗的本箱数量，≥ 1（默认 1）',
      'gp.negTitle': '谈判参数（negotiation，终端机）',
      'gp.negRounds': '谈判轮数上限（rounds）',
      'gp.negRoundsHelp': '0 = 默认 5 轮；> 5 按的上限 5 生效',
      'gp.negTimeout': '倒计时（timeout_minutes）',
      'gp.negTimeoutHelp': '谈判倒计时分钟数；0 = 默认 180 分钟',
      'gp.negBias': '报价偏移（price_bias）',
      'gp.negBiasHelp': '终端报价 = 表价 × (1 + bias)；-0.9–9.0，0 = 原价，负数更便宜',

      'grade.title': '奖池（grade1 消费级 → grade5 保密级）',
      'grade.add': '＋ 添加物品',
      'grade.priceHint': '价格：在 _prices.json 定价（未定价 → 终端机不售、拆解 0、加载报错）',
      'grade.empty': '（空档：无物品）',
      'grade.switchCustom': '切换为自定义档位',
      'grade.addTier': '＋ 添加档位',
      'grade.customHelp': '自定义档位模式：档位从低到高排列，id 唯一必填，整体替代五档 + random 权重（空档位会被跳过）',
      'grade.tierUp': '档位上移（更稀有方向）',
      'grade.tierDown': '档位下移（更常见方向）',
      'grade.tierDel': '删除该档位',
      'grade.tierId': '档位 id',
      'grade.tierIdHelp': '档位唯一 id（pity / announce_above 引用它）；留空导出时按 tierN 兜底',
      'grade.tierName': '显示名',
      'grade.tierNameHelp': '界面显示名，留空 = 用 id',
      'grade.tierColor': '颜色',
      'grade.tierColorHelp': '#RRGGBB；留空 = 白色',
      'grade.tierWeight': '权重',
      'grade.tierWeightHelp': '档位权重（相对值），默认 1；0 = 该档永不 roll；> 10000 钳制',
      'grade.tierStock': '档位库存',
      'grade.tierStockHelp': '该档累计可开次数（内存态，重启回满）；留空 = 无限',

      'grade.expandAll': '全部展开',
      'grade.collapseAll': '全部折叠',

      'item.source': '来源',
      'item.sourceHelp': '来源三选一：物品 ID / 物品标签（#开头，加载时展开） / 战利品表',
      'item.countHelp': '数量：单个 = 1；固定 = 填数字；区间 = 在 min–max 间随机',
      'item.enchantHelp': '无 = 不带附魔；随机 = 按物品可附魔性随机；指定 = 自定义 id 与等级（id 留空 = 随机可附魔项 + 等级窗口）',
      'item.enchantIdHelp': '附魔注册 id，如 minecraft:sharpness；留空 = 随机可附魔项（按等级窗口）',
      'item.enchantLevelHelp': '附魔等级，支持固定值或区间',
      'item.variantFieldHelp': '变体写入的字段：枪械用 GunId，弹药用 AmmoId，任意模组通用标记用 VariantId（1.21+ 写入 custom_data，1.20.x 写入 tag）',
      'item.source.id': '物品 ID',
      'item.source.tag': '物品标签 (#)',
      'item.source.loot': '战利品表',
      'item.remove': '删除',
      'item.up': '上移',
      'item.down': '下移',
      'item.count': '数量',
      'item.count.single': '单个 (1)',
      'item.count.fixed': '固定',
      'item.count.range': '区间',
      'item.to': '到',
      'item.weight': '权重',
      'item.weightHelp': '0 = 临时禁用该条',
      'item.note': '备注',
      'item.notePh': '自定义展示名',
      'item.noteHelp': '备注名（仅网页展示用）：概率表里优先显示；游戏端会忽略该字段',
      'item.enchant': '附魔',
      'item.enchant.none': '无',
      'item.enchant.any': '随机附魔',
      'item.enchant.custom': '指定',
      'item.enchantId': '附魔 ID',
      'item.enchantLevel': '等级',
      'item.enchantLevel.fixed': '固定',
      'item.enchantLevel.range': '区间',
      'item.variant': '变体（TACZ/通用）',
      'item.variantHelp': '如 tacz:ak47 → 1.21+ 写入 components.minecraft:custom_data，1.20.x 写入 tag: {GunId:"..."}；价键为 id#变体',
      'item.variantField': '变体字段',
      'item.convertForm': '转换为本版本写法',
      'item.convertFormHint': '在已知联动写法间迁移：TACZ 枪（GunId）、召唤箱（BlockEntityTag ⇄ block_entity_data）、拔刀剑（bladeState ⇄ slashblade:blade_state）。NBT 侧支持 SNBT 字符串与 JSON 对象两种形态。',
      'item.nbt': '原始 NBT tag（高级）',
      'item.nbtHelp': 'SNBT 或 JSON 对象，如 {GunId:"tacz:ak47"}',
      'item.adv': '高级数据（原始 NBT / Data Components）',
      'item.advFilled': '已填写',
      'item.copy': '复制',
      'item.hiddenAdvEnchant': '附魔',
      'item.hiddenAdvTacz': 'TACZ',
      'item.hiddenAdvNbt': 'NBT',
      'item.hiddenAdvHint': '这些字段需开启顶部「高级」开关才能编辑（点击即可打开）',
      'item.pasteItems': '批量粘贴',
      'item.pasteTitle': '粘贴物品（写入当前奖池）',
      'item.pastePh': '支持 JSON 对象/数组，或每行一个物品 ID（如 minecraft:stone）；也可直接粘贴游戏内 /csbox nbt hand 的输出（聊天标题/复制按钮行会自动识别；输出过长时请点聊天里的复制按钮）。',
      'item.copied': '已复制该物品的 JSON',
      'item.components': 'Data Components（JSON）',
      'item.componentsHelp': '如 {"minecraft:enchantments":{"minecraft:power":5}}',

      'tacz.title': 'TACZ 专属字段',
      'tacz.tutorialBtn': '查看 TACZ 导入教程',
      'tacz.tutorialTitle': 'TACZ 枪械/弹药导入教程',
      'tacz.tutorial': '<ol>' +
        '<li>打开「TACZ 专属字段」开关（自动模式下 1.21.1 / Forge 1.20.1 已开启）。</li>' +
        '<li>在奖池点「＋ 添加物品」，来源选 <b>物品 ID</b>，物品框填入枪械或弹药 ID：' +
        '<ul><li>枪械：<code>tacz:modern_kinetic_gun</code></li>' +
        '<li>弹药：<code>tacz:ammo</code></li></ul></li>' +
        '<li>填写「TACZ 变体」：' +
        '<ul><li>枪械：变体字段保持 <code>GunId</code>，值填枪械名，如 <code>tacz:ak47</code></li>' +
        '<li>弹药：变体字段改为 <code>AmmoId</code>，值填弹药名，如 <code>tacz:556x45</code></li></ul></li>' +
        '<li>高级方式：不用变体输入，直接在「原始 NBT tag」粘贴 ' +
        '<code>{GunId:"tacz:ak47"}</code>（或 <code>{AmmoId:"tacz:556x45"}</code>）。</li>' +
        '<li>价格表会自动生成 <code>id#变体</code> 键（如 ' +
        '<code>tacz:modern_kinetic_gun#tacz:ak47</code>），填上武库点数即可。</li>' +
        '<li><b>26.x 默认不支持 #变体 键</b>：数据按纯 id 价回退并提示；如需在 26.x ' +
        '使用可强制启用开关，但服务端是否接受取决于你的整合包。</li>' +
        '<li>下载 <code>箱名.json</code> 与 <code>_prices.json</code> 放入 ' +
        '<code>config/csbox/</code>（_prices.json 全局一份），游戏内执行 ' +
        '<code>/csbox reload</code> 生效。</li>' +
        '<li>参考联动包示例：仓库 <code>compat-packs/tacz-pack/</code>（枪械箱 + 价格表）。</li>' +
        '</ol>',
      'tacz.help': '在物品上显示 TACZ 变体 / 原始 NBT 输入，并允许 id#变体 价格键。自动时跟随所选版本；点击开关可强制启用/禁用。',
      'tacz.state.auto': '自动',
      'tacz.state.yes': '当前版本支持变体键',
      'tacz.state.no': '当前版本默认不支持变体键',
      'tacz.state.on': '已启用',
      'tacz.state.off': '已禁用',
      'tacz.tip': '循环切换：自动 → 启用 → 禁用',

      'prices.title': '价格表（_prices.json）',
      'prices.help': '物品池里的每个 id 物品都必须定价（未定价会在游戏加载时报错，终端机也不售卖）。同一 id 全局同价。价格可填固定值（1500）或范围（1500-3000）：范围价每次终端机报价/拆解时随机取整。',
      'econ.title': '概率与价值一览',
      'econ.summary': '已定价 {n} · 未定价 {u}',
      'econ.colGrade': '档位',
      'econ.colChance': '开出概率',
      'econ.colItems': '{n} 项',
      'econ.colEV': '期望价值',
      'econ.total': '单开期望',
      'econ.recycle': '拆解期望',
      'econ.note': '范围价按中值计；未定价物品计 0；拆解回收按每物品价 × 90% 向上取整后加权。实际游戏内概率以服务端为准。',
      'econ.warnAllUnpriced': '箱内所有 id 物品都未定价，期望价值为 0',
      'econ.warnSomeUnpriced': '{n} 项物品未定价，未计入期望价值',
      'econ.warnGradeUnpriced': '第 {grade} 档全部物品未定价，开到该档期望为 0',
      'econ.warnEmpty': '所有档位都是空的，没有可开出的物品',
      'econ.warnNoWeight': 'random 未设置或全为 0：箱子不可开启，请给至少一个档位正权重',
      'prices.key': '物品键',
      'prices.price': '价格（武库点数）',
      'prices.recycle': '拆解回收（×90% 向上）',
      'prices.state': '状态',
      'prices.state.priced': '已定价',
      'prices.state.default': '未定价（加载报错）',
      'prices.state.extra': '额外键',
      'prices.variantUnsupported': '该版本不支持 #变体 键',
      'prices.addKey': '＋ 添加额外键',
      'prices.addKeyPh': '如 minecraft:emerald 或 id#变体',
      'prices.priceHelp': '武库点数：固定价 1500 或范围 1500-3000（闭区间随机，导出为 [1500, 3000]）；物品池 id 必须定价，留空会导致加载报错',
      'prices.addKeyHelp': '手动添加价格键（物品池之外也能定价）：ns:path 或 ns:path#变体',
      'prices.remove': '移除',
      'prices.paste': '批量导入',
      'prices.pasteTitle': '批量导入价格',
      'prices.pastePh': '每行：键 <Tab/空格> 价格，如 minecraft:emerald 4500 或 minecraft:golden_apple 400-600；也可直接粘贴 _prices.json 内容（支持 [min,max]）。',
      'prices.importCrates': '导入箱子 JSON',
      'prices.crateTitle': '从箱子 / 终端机 JSON 导入',
      'prices.crateFiles': '选择文件（可多选）',
      'prices.crateHint': '粘贴或选择一个或多个箱子 / 终端机 JSON（可连续粘贴多个文件内容，也兼容 _prices.json）。自动提取奖池物品键与旧版内联 price：表内已有价不会被覆盖，同键多个价格取平均；#tag / 战利品表条目无法定价，将跳过。',

      'preview.boxTab': '箱子 JSON',
      'preview.pricesTab': '价格表 JSON',
      'preview.download': '下载当前',
      'preview.downloadAll': '下载全部',
      'preview.copy': '复制',
      'preview.compact': '精简输出（省略默认值）',
      'view.json': 'JSON 预览',
      'view.prob': '概率表',
      'common.sep': '；',
      'view.switch': '预览视图切换',
      'prob.title': '概率表',
      'prob.item': '物品',
      'prob.inGrade': '档内概率',
      'prob.overall': '综合概率',
      'prob.disabled': '（权重 0，已禁用）',
      'prob.emptyGrade': '该档没有物品：抽中此档时游戏会回退到更低档',
      'prob.unopenable': 'random 权重全为 0：该箱子将被游戏端拒绝（不可开启）',
      'prob.note': '综合概率 = 等级权重占比 × 档内物品权重占比（与游戏 OddsCalculator 一致）；空档按游戏回退规则落到更低档。',
      'preview.copied': '已复制到剪贴板',
      'preview.copyFailed': '复制失败：请手动全选复制',

      'validate.title': '校验结果',
      'validate.ok': '未发现问题',
      'validate.errors': '错误 {n}',
      'validate.warns': '警告 {n}',
      'validate.infos': '提示 {n}',
      'validate.jump': '点击定位到对应输入框',

      'v.fileNameRequired': '文件名不能为空（它决定箱子 id）',
      'v.fileNameChars': '文件名含非法字符：只允许小写字母、数字、_ . / -',
      'v.nameRequired': '显示名称不能为空',
      'v.badType': '未知类型（应为 csbox 或 terminal）',
      'v.terminalNoKey': '终端机禁止使用 key 字段',
      'v.badDrop': 'drop 必须是 0.0–1.0 的数字',
      'v.badIcon': 'icon 为整数时需在 0 – 2147483647 之间（游戏端按 Java int 读取）',
      'v.iconModelUnsupported': '当前版本不支持 ns:path 模型 id 图标（仅 26.x 支持），将回退默认外观；请改用整数 CustomModelData',
      'v.badRandom': 'random 必须是恰好 5 个 0–10000 的整数',
      'v.randomDefault': 'random 留空/全为 0：该箱子不可开启（需至少一个正权重）',
      'v.badEntity': 'entity 应为实体 ID 列表，或 [ID, 概率] 交替（概率 0–1）',
      'v.badEntityId': '实体 ID 应为 ns:path 格式（如 minecraft:zombie）',
      'v.entityDanglingRate': '该行只有概率没有实体 ID：会导出为孤立的数字，游戏端会忽略或报错（请补上 ID 或删除该数字）',
      'v.requiresEmpty': 'requires 中包含空项（逗号分隔）',
      'v.badDiscount': 'discount 必须是 0.0–1.0 的数字',
      'v.badStock': 'stock 必须是 ≥ -1 的整数',
      'v.badMaxPer': 'max_per_player 必须是 ≥ -1 的整数',
      'v.badCooldown': 'cooldown_seconds 必须是 ≥ 0 的整数',
      'v.badPityGrade': 'pity.grade 必须是 consumer/industrial/mil_spec/restricted/classified 之一（自定义档位模式填档位 id）',
      'v.badPityEvery': 'pity.every 必须是 ≥ 2 的整数',
      'v.pityHalfFilled': '保底只填了一半：grade 和 every 必须同时填写，否则导出时会整体丢弃',
      'v.tooManyKeys': 'keys 超过 8 把：游戏端网络同步只保留前 8 把',
      'v.badKeyId': 'keys 中存在非法钥匙 id（应为 ns:path 格式）',
      'v.badWear': 'wear 端点必须是 0.0–1.0 的数字',
      'v.badWearRange': 'wear 的 max 小于 min：导出时 max 会被收敛为 min（区间塌缩为定点）',
      'v.badBonus': 'bonus.chance 必须是 0.0–1.0 的数字',
      'v.badFishing': 'fishing_rate 必须是 0.0–1.0 的数字',
      'v.badAnnounce': 'announce_above 为数字时必须是 ≥ 0 的档位序号',
      'v.announceOff': 'announce_above = 0：等于关闭全服播报',
      'v.announceLevelHigh': 'announce_above = {level} 超过档位总数 {n}：任何掉落都不会触发播报',
      'v.badAnnounceId': 'announce_above「{id}」不是有效档位 id（legacy 五档 id 或自定义档位 id）',
      'v.badIso': '时间窗必须是带时区的 ISO-8601（Z 或 ±HH:MM），如 2026-12-24T00:00:00+08:00——游戏端无法解析时会忽略该字段并报错',
      'v.windowReversed': 'available_from 晚于 available_until：整个时间窗恒为关闭',
      'v.badOpenCost': 'open_cost 必须是 ≥ 0 的整数',
      'v.badSoundId': 'sound 应为 ns:path 音效注册 id（非法 id 播放默认音）',
      'v.badUpgradeTarget': 'upgrade.target「{id}」不是合法箱子 id（小写字母、数字、_ . / -）',
      'v.badUpgradeConsume': 'upgrade.consume 必须是 ≥ 1 的整数',
      'v.badNegRounds': 'negotiation.rounds 必须是 ≥ 0 的整数',
      'v.negRoundsClamped': 'negotiation.rounds 超过 5：游戏端按上限 5 生效',
      'v.badNegTimeout': 'negotiation.timeout_minutes 必须是 ≥ 0 的整数',
      'v.badNegBias': 'negotiation.price_bias 必须在 -0.9 – 9.0 之间',
      'v.tooManyTiers': 'grades 超过 64 档：游戏端拒绝加载（上限 64）',
      'v.tierIdRequired': '第 {n} 档缺少 id：游戏端会跳过该档',
      'v.tierDup': '档位 id「{id}」重复：游戏端会跳过重复档',
      'v.tierWeight': '档位权重必须是 0–10000 的整数（0 = 该档永不 roll）',
      'v.tierColor': '档位颜色必须是 #RRGGBB（非法颜色游戏端报错并回退白色）',
      'v.tierStock': '档位库存必须是 ≥ 0 的整数',
      'v.randomIgnoredCustom': '已启用自定义档位：random 五档权重被忽略（档位权重在各档位卡片内设置）',
      'v.gradeEmpty': '“{grade}”为空档，该档将没有物品',
      'v.allGradesEmpty': '所有档位都是空的：箱子将开不出任何物品',
      'v.itemSourceRequired': '第 {n} 条缺少来源（id / tag / loot_table 三选一）',
      'v.badItemId': '物品 ID 建议为 ns:path 格式',
      'v.tagNeedsHash': 'tag 必须以 # 开头（纯 NBT 请填到“原始 NBT tag”）',
      'v.badLootTable': '战利品表建议为 ns:path 格式',
      'v.badCount': 'count 必须是 ≥1 的整数，或 [min,max] 区间',
      'v.badWeight': 'weight 必须是 ≥0 的整数',
      'v.badEnchantLevel': '附魔等级需要 ≥1 的整数或区间',
      'v.badVariant': '变体应为 ns:path 格式（如 tacz:ak47）',
      'v.variantConflict': 'TACZ 变体与原始 NBT tag 不能同时填写',
      'v.badComponents': 'components 不是合法 JSON 对象',
      'v.badComponentKey': '组件键「{key}」不是 ns:path 形态',
      'v.entityDataMissingId': 'block_entity_data/entity_data 缺少字符串 "id" 键——游戏会丢弃整个组件（预览/召唤行为失效）',
      'v.customDataVariantHint': 'custom_data 带变体标记 {field}={value}：确认 _prices.json 有对应「id#变体」价键（/csbox nbt hand 会输出）',
      'v.badTag': 'NBT tag 无法解析（SNBT 应以 { 开头）',
      'v.badTagSnbt': 'tag SNBT 语法错误：{msg}',
      'v.badPriceKey': '价格键应为 ns:path 或 ns:path#变体',
      'v.badPriceValue': '价格必须是固定非负整数（1500）或范围（1500-3000，min≤max；上限 2147483647）',
      'v.unpricedItem': '未定价：该物品未在 _prices.json 定价，游戏加载该箱子会报错（终端机不售卖、拆解 0），请补价',
      'v.unknownItem': '游戏同步列表里没有「{id}」——可能是拼写错误或不在当前整合包，请确认',
      'v.unknownEntity': '游戏同步列表里没有生物「{id}」，请确认拼写',
      'v.unknownPriceKey': '价格键「{id}」不在游戏同步列表里，请确认拼写',
      'v.variantUnsupported': '当前版本不支持 #变体 键：回退纯 id 价',
      'v.componentsIgnored': '该版本（1.20.1）会忽略 components，请改用原始 NBT tag',

      'toast.newDone': '已新建空箱子',
      'toast.fileCreated': '已新建草稿',
      'toast.fileDuplicated': '已复制草稿',
      'toast.fileDeleted': '草稿已删除',
      'toast.fileRenamed': '已重命名为「{name}」',
      'toast.importBox': '已导入箱子：{file}',
      'toast.importPrices': '已合并价格表（{n} 条）',
      'toast.migrated': '迁移 {n} 条旧版 price 到价格表（冲突取平均，已有价优先）',
      'toast.ignoredBadPrice': '发现 {n} 条非法 price（负数/小数/非数字），已忽略',
      'toast.invalidJson': 'JSON 解析失败：{err}',
      'toast.unknownType': '无法识别文件类型（箱子 vs 价格表）',
      'toast.legacyImported': '已按旧格式导入 {file}：迁移 {n} 条 price，识别为{type}，导出为新版格式',
      'toast.legacyImportedNoPrice': '已按旧格式导入 {file}（无内联 price），识别为{type}，导出为新版格式',
      'toast.legacyWeightsReversed': '检测到旧版权重反序，已自动反转（可用 Ctrl+Z 撤销）',
      'toast.legacyNotBox': '旧格式导入仅支持箱子/终端机配置 JSON（含 grade1-5 奖池）；价格表请用普通「导入」',
      'toast.example': '已载入示例：{name}',
      'toast.saved': '状态已自动保存到本地',
      'toast.pastedItems': '已粘贴 {n} 条物品',
      'toast.pastedItemsWithKeys': '已粘贴 {n} 条物品，并生成 {keys} 条变体价键（0 = 占位价，请改成实际价格）',
      'toast.itemConverted': '已转换形态（迁移：{keys}）',
      'toast.itemConvertNone': '没有可转换的形态：需要 JSON 对象形态的 tag 或带已知联动键的 components',
      'toast.pastedPrices': '已导入 {n} 条价格',
      'toast.pasteBad': '有 {n} 行无法解析，已跳过',
      'toast.crateImportNone': '未找到可识别的箱子 / 价格表 JSON（箱子需包含 grade1~grade5 奖池）',
      'toast.crateBadDocs': '{n} 个片段无法解析为 JSON，已跳过',
      'toast.crateImportedBoxes': '已扫描 {n} 个箱子文档',
      'toast.crateImportedPriced': '{n} 个键填入价格',
      'toast.crateImportedPriceRows': '{n} 条价格表条目并入',
      'toast.crateImportedEmpty': '{n} 个键待定价（已加入表）',
      'toast.crateImportedKept': '{n} 个键已有价保持不变',
      'toast.crateFilesLoaded': '已读入 {n} 个文件',
      'toast.handTruncated': '/csbox nbt hand 输出被截断，请点击聊天里的「点击复制完整 JSON」按钮后再粘贴',
      'toast.linkCopied': '分享链接已复制到剪贴板',
      'toast.linkTooLong': '链接较长（{n} 字符），若打不开建议改用"下载全部"分享文件',
      'toast.saveFailed': '状态保存失败（本地存储不可用或已满），刷新后更改可能丢失',
      'toast.linkLoaded': '已从分享链接恢复配置（可用 Ctrl+Z 撤回覆盖）',
      'toast.packImported': '已从游戏 config/csbox 导入 {n} 个箱子文件',
      'toast.packPrices': '合并价格表 {n} 条',
      'toast.packFailed': '配置链接解码失败，已打开空白编辑器',
      'toast.packUnsupported': '当前浏览器不支持解压配置链接（需要 DecompressionStream），已打开空白编辑器',
      'toast.packNone': '链接中没有可导入的箱子配置',
      'toast.packDup': '这条链接的箱子配置已导入过，不会重复创建草稿',
      'toast.packOverwrote': '已覆盖 {n} 个与游戏配置不同的文件',
      'toast.packKept': '保留为独立草稿 {n} 个',
      'swap.title': '游戏文件有改动',
      'swap.hint': '「{name}」在游戏里已与本链接不同：',
      'toast.workspaceEmpty': '工作区是空的，没有内容可分享',
      'toast.workspaceCopied': '整工作区分享链接已复制（含全部草稿）',
      'toast.workspaceBad': '工作区链接无效或已损坏，已打开空白编辑器',
      'toast.workspaceDup': '这条工作区链接的草稿都已导入过',
      'toast.workspaceImported': '已从分享链接导入 {n} 个草稿',
      'toast.workspaceTooLong': '草稿太多，链接长度 {n} 已超浏览器上限，请删减草稿或改用导出文件',
      'toast.wsUnsupported': '当前浏览器不支持压缩分享（需要 CompressionStream）',
      'toast.packBroken': '{n} 个文件 JSON 损坏，已在导入框中打开供修正；改名后的文件会存为新草稿',
      'toast.packItems': '已同步 {n} 项游戏物品到物品补全（保存在浏览器本地）',
      'toast.packEntities': '已同步 {n} 项生物 id 到生物补全',
      'toast.advancedOn': '已开启高级模式',
      'toast.notFound': '未找到指定文件',

      'import.title': '粘贴 JSON 导入',
      'import.placeholder': '粘贴一个箱子 JSON 或 _prices.json 内容…（旧版内联 price 会自动迁移到价格表）',
      'import.do': '导入',
      'import.cancel': '取消',
      'app.importLegacy': '旧格式导入',
      'legacy.title': '旧格式导入（v2.0.1 之前）',
      'legacy.hint': '粘贴旧版箱子/终端机 JSON（物品行可含内联 price），无需填写文件名；「选择文件」导入会自带文件名——文件名为 terminal.json 的旧终端机会自动识别为终端机并移除 key。price 自动迁移到 _prices.json，导出始终按当前版本新格式。',
      'legacy.fileBtn': '选择文件',
      'legacy.do': '旧格式导入',
      'legacy.cancel': '取消',
      'type.terminal': '终端机',
      'type.csbox': '普通宝箱',
      'paste.cancel': '取消',
      'paste.do': '确定',
      'tutorial.close': '关闭',

      'help.tutorialTitle': '配置教程',
      'help.tutorial': '<p>三步上手：<b>「示例」导入一个成箱</b> → 改档位与物品 → 「价格表」页补齐价格，然后 <b>「下载全部」</b>把两个文件放进游戏 <code>config/csbox/</code> 文件夹，游戏内执行 <code>/csbox reload</code> 生效。</p>' +
        '<ul>' +
        '<li><a href="https://gitee.com/hou-xiangling/CS2-Box/tree/main/docs/tutorials" target="_blank" rel="noopener">打开在线图文教程（Gitee，与游戏内 /csbox help 的链接相同）</a>：各版本中英双语齐全，最新 v2.0.3。</li>' +
        '<li>游戏内输入 <code>/csbox help</code> 也有可点击的教程链接。</li>' +
        '<li>想让 AI 帮你从零写一箱？点工具栏「AI 提示词」复制提示词，发给任意 AI 助手。</li>' +
        '<li>AI / 命令行用户：提示词自带离线自检器（<a href="https://wikkd.github.io/CS2-Box/cli/csgo-box-validate.mjs" target="_blank" rel="noopener">下载 csgo-box-validate.mjs</a>，node 运行，用法见提示词窗口）。</li>' +
        '</ul>',
      'toast.promptCopied': '提示词已复制，粘贴给 AI 助手即可',
      'prompt.title': 'AI 配置提示词',
      'prompt.hint': '复制下面整段提示词，发给任意 AI 助手（ChatGPT / Claude / 本地模型都行）：它会先探测你的游戏环境与版本，再按 CS2-Box 的格式写箱子（有文件访问能力的助手会直接读 mods 文件夹和现有价格表），提示词还自带在线教程链接与离线自检命令。把 AI 回答里的两个 JSON 分别用「导入」粘进来即可继续编辑。',
      'prompt.copy': '复制提示词',
      'prompt.close': '关闭',
      'prompt.text': '你是 Minecraft 模组「CS2-Box（CS 宝箱）」的配置助手。写箱子前先探测我的游戏环境（见下），再按我的需求产出可直接使用的配置。最终回答按顺序给出：①一句环境摘要（版本线与加载器、关键内容模组、价格表沿用情况）②箱子 JSON 代码块 ③统一价格表 JSON 代码块。\n' +
        '\n' +
        '## 第一步：探测环境（不报环境就不要凭空写）\n' +
        '- 有文件/命令行访问能力（IDE / CLI 助手等）：\n' +
        '  1. 定位游戏实例（.minecraft 或整合包根目录），从 mods/ 的 jar 文件名与 mods.toml / fabric.mod.json 判断加载器与 MC 版本\n' +
        '  2. 列出已装内容模组（TACZ、PointBlank、Epic Fight、拔刀剑、暮色/森罗等）——箱内物品和 requires 前置只能来自实际已装的模组，不许写不存在的 id\n' +
        '  3. 读 config/csbox/_prices.json（若存在）：已有 id 的价格原样沿用，只为新增 id 补价，键风格保持一致\n' +
        '  4. 看一眼 config/csbox/ 现有箱子，box_id 避免重名\n' +
        '- 没有文件访问能力：先问我三件事——MC 版本与加载器、装了哪些内容模组、要不要沿用现有价格表；我答完再动笔\n' +
        '- 探测结果不确定时按最保守写法：纯 id 物品 + 纯 id 价格（全版本通吃）\n' +
        '\n' +
        '## 版本能力速查（按探测结果选写法）\n' +
        '- 26.x（26.1.2 / 26.2，任意加载器）：物品修饰用 components 数据组件；icon 可用 "ns:path" 物品模型 id；不支持 TACZ #变体 价格键\n' +
        '- 1.21.1（NeoForge / Fabric）：components 与 TACZ #变体 都可用；icon 只能整数 CustomModelData\n' +
        '- Forge 1.20.1 / 1.18.2：物品修饰用 legacy NBT "tag"；TACZ #变体 可用；icon 只能整数 CustomModelData\n' +
        '\n' +
        '## 文件位置\n' +
        '- 箱子：config/csbox/<box_id>.json。box_id 即文件名（去掉 .json），只允许小写字母、数字和 _ . / -。\n' +
        '- 价格表：config/csbox/_prices.json。全局一份，所有箱子共用。\n' +
        '\n' +
        '## 箱子 JSON 常用字段（全部可选，按需出现）\n' +
        '- name：显示名，可带 "#RRGGBB " 颜色前缀（如 "#FF5555 武器供应商终端"）。\n' +
        '- type："csbox"（普通宝箱，默认，可省略）或 "terminal"（终端机，玩家用钱购买）。终端机禁止 key 字段。\n' +
        '- key：开启所需钥匙物品 id（如 "csgobox:csgo_key1" 金钥匙；"minecraft:air" = 免钥匙）。\n' +
        '- drop：实体掉落概率 0.0-1.0（留空用默认）。\n' +
        '- entity：掉落来源生物，扁平交替列表，如 ["minecraft:zombie", 0.5, "minecraft:skeleton"]（id 后可跟该生物专属概率，省略则用 drop）。\n' +
        '- 档位（两种写法二选一）：\n' +
        '  - 旧式：random:[w1,w2,w3,w4,w5]（grade1..grade5 的权重，显式 0 = 该档不参与）+ grade1..grade5 各档物品数组。\n' +
        '  - 自定义：grades:[{"id":"tier1","name":"常见","color":"#9DA2A6","weight":60,"items":[...]},...]（id 缺省 tier1..N，weight 缺省 1，可加 stock；自定义档位会整体取代旧式写法）。\n' +
        '- icon：整数 = CustomModelData；"ns:path" = 物品模型 id（26.x 直接渲染）。\n' +
        '- requires：前置模组 id 数组（如 ["tacz"]；玩家未装该模组则整箱跳过）。\n' +
        '- pity：{"grade":"tier5","every":50,"first_open":true}（保底：每 50 开未出该档则强制给一次；every >= 2；first_open = 首开必给）。\n' +
        '- 其他：wear:[0.0,1.0] 磨损区间；open_cost 每次开箱点数；upgrade:{"target":"另一箱id","consume":9} 升级合成；bonus:{"chance":0.1,"mode":"double"}；hide_odds 隐藏概率提示；allow_bulk 关批量开箱；keys:[额外钥匙id]；negotiation:{"rounds":3,"timeout_minutes":60,"price_bias":-0.2} 终端机砍价。\n' +
        '- 终端机专用：discount 折扣；stock 库存；max_per_player 每人限购；cooldown_seconds 冷却；permission 权限节点。\n' +
        '\n' +
        '## 物品条目（items / gradeN 数组元素）\n' +
        '- 普通物品：{"id":"minecraft:diamond","count":1,"weight":10,"note":"钻石"}。count 可为固定数或 [最小,最大]；weight 是档内权重（默认 1）；note 是概率表显示名。\n' +
        '- 方块标签：{"tag":"#minecraft:logs"}；战利品表：{"loot_table":"minecraft:chests/simple_dungeon"}。\n' +
        '- 附魔："enchant":true（随机附魔）或 "enchant":{"id":"minecraft:sharpness","level":3}（level 可 [min,max]）。\n' +
        '- 数据组件（26.x）："components":{"minecraft:enchantments":{"minecraft:power":5}}。\n' +
        '- TACZ 枪械：{"id":"tacz:modern_kinetic_gun","tag":{"GunId":"tacz:ak47"}}（tag 也可写 SNBT 字符串 "{GunId:\\"tacz:ak47\\"}"，两形态都收），弹药用 {"AmmoId":"tacz:556x45"}；价格键相应为 "tacz:modern_kinetic_gun#tacz:ak47"（26.x 默认不支持 #变体 键）。枪械/弹药 id 以玩家实际安装的 TACZ 版本为准，用 --from-jar 列出，别凭记忆编。\n' +
        '\n' +
        '## 价格表 _prices.json\n' +
        '- 平铺对象："minecraft:diamond": 1500（固定价）或 "minecraft:iron_ingot": [100, 300]（范围价，终端机报价/拆解时随机取整）。\n' +
        '- 铁律：箱内每个物品 id 都必须在价格表里有价，缺一个整箱拒载（加载时报错）。\n' +
        '\n' +
        '## 教程与自检\n' +
        '- 本提示词已含全部必需规则，一般无需再抓教程或解包模组 jar；需要更深入的成箱示例再看：\n' +
        '  https://gitee.com/hou-xiangling/CS2-Box/tree/main/docs/tutorials\n' +
        '- 有命令行能力时先取离线校验器（与网页编辑器同一套规则），它自带三个省时命令：\n' +
        '  curl -fsSL https://wikkd.github.io/CS2-Box/cli/csgo-box-validate.mjs -o csgo-box-validate.mjs\n' +
        '  node csgo-box-validate.mjs --schema                    # 全部字段速查表（动笔前看，别凭记忆猜字段）\n' +
        '  node csgo-box-validate.mjs --catalog                   # 内置通用物品/实体/钥匙 id（带显示名）\n' +
        '  node csgo-box-validate.mjs --from-jar mods/tacz-1.1.8.jar   # 从实际安装的 TACZ jar 列出全部 GunId/AmmoId/AttachmentId（零解压）\n' +
        '- 回答前自检：node csgo-box-validate.mjs <箱子>.json --prices _prices.json --version <探测到的版本键>\n' +
        '  把自检输出（或加 --json 的机器可读结果）贴在两个 JSON 之后；没有命令行能力就跳过，并提醒玩家把 JSON 粘进网页编辑器「导入」验证。\n' +
        '\n' +
        '## 产出要求\n' +
        '1. 先给环境摘要再给 JSON：版本线与加载器、关键内容模组、沿用/新增价格条数；信息不全先问我\n' +
        '2. 需求不明先问：箱子主题、档位数、各档价值梯度、掉落生物还是终端机、要不要钥匙\n' +
        '3. 概率与价值要合理：低档 weight 大价格低，高档 weight 小价格高\n' +
        '4. 输出前自查：物品 id 在「该 MC 版本 + 已装模组」里真实存在且带命名空间；每个 id 都进了价格表；JSON 语法合法；box_id 字符合法\n' +
        '5. 两个 JSON 之后附一句部署说明：文件放进 config/csbox/ 后游戏内 /csbox reload 生效（可用 /csbox validate 预检）\n' +
        '\n' +
        '我的需求：（在这里写你的箱子想法，例如「末日废土风格的武器终端机，四档，单件价 100-50000」）',

      'example.title': '内置示例',
      'example.load': '载入',
      'example.close': '关闭',
      'example.compatTitle': '官方联动包模板',
      'example.compatLoad': '导入',
      'version.note': '版本提示',
    },

    en: {
      'app.title': 'CS2-Box Box Config Editor',
      'app.titlePrices': 'CS2-Box Price Table Editor',
      'app.subtitle': 'Visual editor for config/csbox crates / terminals and the unified price table',
      'app.lang': 'Language',
      'app.version': 'Game version',
      'app.new': 'New',
      'app.import': 'Import',
      'app.example': 'Examples',
      'app.tutorial': 'Tutorial',
      'app.tutorialTitle': 'Open the online config tutorial',
      'app.aiPrompt': 'AI Prompt',
      'app.aiPromptTitle': 'Copy a ready-made prompt and give it to any AI assistant to draft crates for you',
      'app.undo': '↶ Undo',
      'app.redo': '↷ Redo',
      'app.share': 'Share link',
      'app.shareWs': 'Share All',
      'app.shareWsTitle': 'Encode the whole workspace (all drafts) into one share link',
      'app.applyGame': 'Apply to Game',
      'app.applyGameTitle': 'Write all drafts back to the game\'s config/csbox folder (pick that folder; Chromium browsers only)',
      'app.applyUnsupported': 'This browser cannot write files directly (File System Access API, Chrome/Edge etc.); use Download + place files manually',
      'app.readGame': 'Read from Game',
      'app.readGameTitle': 'Read all boxes and _prices.json from the game\'s config/csbox folder into the workspace (Chromium-only, like Apply to Game)',
      'app.readFailed': 'Failed to read the folder — retry or use Import instead',
      'app.applyEmpty': 'Workspace has no drafts to write',
      'app.applyFailed': 'Writing files failed (folder may be read-only); retry or use Download instead',
      'app.applyDone': 'Wrote {n} box file(s) back',
      'app.applyPrices': 'merged _prices.json written',
      'app.applyConflicts': '{n} draft file-name conflict(s) auto-renamed',
      'app.applyReload': 'run /csbox reload in game to apply',
      'app.advanced': 'Advanced',
      'app.navBox': 'Box Config',
      'app.navPrices': 'Prices',
      'files.title': 'Files',
      'files.add': 'New draft',
      'files.cancel': 'Cancel',
      'files.rename': 'Rename (box id)',
      'files.dup': 'Duplicate draft',
      'files.del': 'Delete draft',
      'files.empty': 'No drafts yet',
      'files.renameTitle': 'Rename draft',
      'files.renameHint': 'New box id (= exported file name; lowercase letters, digits, _ . / - only)',
      'files.renameDo': 'Rename',
      'files.deleteTitle': 'Delete draft',
      'files.deleteHint': 'Delete "{name}"? This cannot be undone.',
      'files.deleteDo': 'Delete',
      'files.slotTitle': 'From game ({name})',
      'time.justNow': 'just now',
      'time.minAgo': '{n}m ago',
      'time.hourAgo': '{n}h ago',
      'time.dayAgo': '{n}d ago',
      'app.theme': 'Toggle light / dark theme',
      'view.sim': 'Simulator',
      'sim.title': 'Open simulation',
      'sim.run1': 'Open ×1',
      'sim.run10': '×10',
      'sim.run100': '×100',
      'sim.reset': 'Reset',
      'sim.count': 'Total opens',
      'sim.stale': 'Config changed — stats below reflect the previous config',
      'sim.result': 'This roll',
      'sim.grade': 'Grade',
      'sim.item': 'Item',
      'sim.hits': 'Hits',
      'sim.actual': 'Actual',
      'sim.theory': 'Theory',
      'sim.empty': 'Pool is empty (all random weights 0 or no items) — nothing to simulate',
      'sim.intro': 'Click "Open ×1" to watch the roll animation, or batch-simulate 10 / 100 opens to see the hit distribution. Same probability model as the game.',
      'sim.noHits': 'No hits in this grade yet',
      'ev.column': 'Exp. value',
      'ev.total': 'Expected value per open',
      'ev.recycle': 'Recycle reference (~90%)',
      'ev.rangeTitle': 'Price range {min}–{max}, EV uses midpoint {mid}',
      'app.foot': 'Recycler: table price ×90% (ceil) back; unpriced items recycle as 0. Put generated files into config/csbox/ and run /csbox reload.',

      'meta.title': 'Basic info',
      'meta.fileName': 'File name (box id)',
      'meta.fileNameHelp': 'becomes the box id: lowercase letters, digits, _ . / - only',
      'meta.name': 'Display name',
      'meta.nameHelp': 'may start with a #RRGGBB color prefix, e.g. #FF5555 Name',
      'meta.nameColor': 'Name color: picking a color inserts the #RRGGBB prefix',
      'meta.type': 'Type',
      'meta.type.csbox': 'Crate (csbox)',
      'meta.type.terminal': 'Terminal',
      'meta.key': 'Key item',
      'meta.keyHelp': 'minecraft:air = keyless; forbidden on terminals',
      'meta.drop': 'Entity drop chance',
      'meta.dropHelp': '0.0–1.0; empty = default',
      'meta.icon': 'Icon',
      'meta.iconHelp': 'integer = CustomModelData; ns:path = item-model id (26.x renders)',
      'meta.iconAdvancedHelp': 'Custom icon: integer = CustomModelData (all platforms; pair with a resource pack that overrides the csgobox:csgo_box model); ns:path = item model id (e.g. minecraft:ender_chest, renders directly on 26.x only)',
      'meta.iconHiddenHint': 'This box already has a custom icon configured (icon field). Turn on "Advanced" in the top bar to view or edit it.',
      'icon.preset': 'Common icons',
      'icon.presetPh': 'Quick pick…',
      'icon.placeholder': 'integer or minecraft:ender_chest',
      'icon.itemModelOk': 'This version supports ns:path model ids — picked icons render directly.',
      'icon.itemModelNo': 'This version (1.21.1 / 1.20.1) does not support ns:path model ids — only integer CustomModelData works; an id would be ignored and fall back to the default look.',
      'meta.enabled': 'Box enabled (v2.0.1)',
      'meta.requires': 'Required mods',
      'meta.requiresHelp': 'Required mod ids, comma-separated; missing any skips this box with an error (v2.0.1)',

      'drop.title': 'Drops and grade weights',
      'drop.entity': 'Dropping entities',
      'drop.entityAdd': 'Add entity',
      'drop.entityDel': 'Remove entity',
      'drop.entityEmpty': 'No entities configured (the box will not spawn entities)',
      'drop.entityId': 'Entity id',
      'drop.entityRate': 'Chance (optional)',
      'drop.random': 'Grade weights (grade1 consumer → grade5 classified)',
      'drop.randomHelp': 'empty or 0 = default; >10000 is clamped',
      'drop.randomCustomNote': 'Custom tier mode: per-tier weights live in each tier card of the prize pools (the random five-slot weights are retired)',
      'drop.entityIdHelp': 'Entity id, e.g. minecraft:zombie; any mod entity works',
      'drop.entityRateHelp': 'Chance 0.0-1.0; empty = default',

      'term.title': 'Terminal options (v2.0.1, terminals only)',
      'term.discount': 'Price discount (0.2 = 20% off)',
      'term.stock': 'Stock limit (-1 = unlimited)',
      'term.maxPer': 'Max opens per player (-1 = unlimited)',
      'term.cooldown': 'Open cooldown seconds (0 = none)',
      'term.permission': 'Permission node (default allow)',
      'term.discountHelp': 'Price discount 0.0-1.0, e.g. 0.2 = 20% off; empty = none',
      'term.stockHelp': 'Stock limit; -1 = unlimited',
      'term.maxPerHelp': 'Max opens per player; -1 = unlimited',
      'term.cooldownHelp': 'Open cooldown in seconds; 0 = none',
      'term.permissionHelp': 'Permission node, e.g. csgobox.open; empty = allow all',

      'gp.title': 'Gameplay extras (v2.0.4)',
      'gp.pityTitle': 'Pity',
      'gp.pityGrade': 'Pity grade (empty = no pity)',
      'gp.pityGradeHelp': 'Target tier: legacy five ids (consumer/industrial/mil_spec/restricted/classified) or a custom grades tier id; both fields must be set',
      'gp.pityEvery': 'Pity interval (opens)',
      'gp.pityEveryHelp': 'After every-1 opens below the target tier, the next open is forced to the target tier or higher; >= 2',
      'gp.pityFirst': 'First open guaranteed (pity.first_open)',
      'gp.pityFirstHelp': 'The very first open is forced to the target tier or above (uses the grade and interval above)',
      'gp.togglesTitle': 'Toggles',
      'gp.hideOdds': 'Hide odds lines (hide_odds)',
      'gp.hideOddsHelp': 'The box item tooltip stops showing the per-grade probability lines',
      'gp.allowBulk': 'Allow bulk open (allow_bulk)',
      'gp.allowBulkHelp': 'When off, Shift+right-click bulk open is refused for this box (default: allowed)',
      'gp.keys': 'Extra keys (keys, comma separated)',
      'gp.keysHelp': 'Multi-key any-of: besides the primary key, holding any listed key opens the box (max 8)',
      'gp.ruleTitle': 'Rule parameters',
      'gp.wearMin': 'Wear range (wear)',
      'gp.wearHelp': 'Random wear window [min, max] applied to dropped items, each 0.0-1.0; empty = 0 / 1; max < min collapses onto min',
      'gp.bonusChance': 'Open bonus (bonus.chance)',
      'gp.bonusHelp': 'Each open triggers a bonus with this chance: double = twice the drop; box = an extra copy of the box itself; 0 = off',
      'gp.bonusDouble': 'Double',
      'gp.bonusBox': 'Extra box',
      'gp.announce': 'Announce threshold (announce_above)',
      'gp.announceHelp': 'Drops at this tier or above are announced server-wide: a tier id (e.g. classified) or tier number (1 = lowest); empty = off',
      'gp.openCost': 'Open cost (open_cost)',
      'gp.openCostHelp': 'Armory points charged per open (>= 0, 0 = free)',
      'gp.fishing': 'Fishing drop rate (fishing_rate)',
      'gp.fishingHelp': 'Chance that reeling in also grants this box (0.0-1.0; empty or 0 = disabled); scaled by the global drop multiplier',
      'gp.availableFrom': 'Available from',
      'gp.availableUntil': 'Available until',
      'gp.availableHelp': 'ISO-8601 window, timezone REQUIRED (Z or ±HH:MM), e.g. 2026-12-24T00:00:00+08:00; opens outside the window are refused',
      'gp.sound': 'Open sound (sound)',
      'gp.soundHelp': 'Custom open-sound registry id; invalid ids fall back to the default sound',
      'gp.upTarget': 'Upgrade target (upgrade.target)',
      'gp.upTargetHelp': 'Target box id for /csbox upgrade (another config file name); empty = not upgradeable',
      'gp.upConsume': 'Upgrade consume (upgrade.consume)',
      'gp.upConsumeHelp': 'Copies of this box consumed per upgrade, >= 1 (default 1)',
      'gp.negTitle': 'Negotiation (terminal only)',
      'gp.negRounds': 'Round cap (rounds)',
      'gp.negRoundsHelp': '0 = default 5; values above 5 clamp to 5',
      'gp.negTimeout': 'Countdown (timeout_minutes)',
      'gp.negTimeoutHelp': 'Negotiation countdown in minutes; 0 = default 180',
      'gp.negBias': 'Price bias (price_bias)',
      'gp.negBiasHelp': 'Terminal offer = table price x (1 + bias); -0.9-9.0, 0 = table price, negative = cheaper',

      'grade.title': 'Prize pools (grade1 consumer → grade5 classified)',
      'grade.add': '+ Add item',
      'grade.empty': '(empty: no items)',
      'grade.priceHint': 'Price: set in _prices.json (unpriced → not sold, recycles 0, load error)',
      'grade.switchCustom': 'Switch to custom tiers',
      'grade.addTier': '+ Add tier',
      'grade.customHelp': 'Custom tier mode: tiers run low → high, ids are required and unique, and the array replaces the five slots + random weights entirely (empty tiers are skipped)',
      'grade.tierUp': 'Move tier up (towards rarer)',
      'grade.tierDown': 'Move tier down (towards common)',
      'grade.tierDel': 'Delete this tier',
      'grade.tierId': 'Tier id',
      'grade.tierIdHelp': 'Unique tier id (referenced by pity / announce_above); falls back to tierN when empty',
      'grade.tierName': 'Display name',
      'grade.tierNameHelp': 'Shown in the UI; empty = use the id',
      'grade.tierColor': 'Color',
      'grade.tierColorHelp': '#RRGGBB; empty = white',
      'grade.tierWeight': 'Weight',
      'grade.tierWeightHelp': 'Relative tier weight, default 1; 0 = never rolls; values above 10000 clamp',
      'grade.tierStock': 'Tier stock',
      'grade.tierStockHelp': 'Total opens allowed from this tier (in-memory, resets on restart); empty = unlimited',

      'grade.expandAll': 'Expand all',
      'grade.collapseAll': 'Collapse all',

      'item.source': 'Source',
      'item.sourceHelp': 'Pick one source: item id / item tag (# prefix, expanded at load) / loot table',
      'item.countHelp': 'Count: single = 1; fixed = a number; range = random between min-max',
      'item.enchantHelp': 'None = no enchant; random = enchant by item suitability; custom = specific id and level (empty id = random applicable enchant + level window)',
      'item.enchantIdHelp': 'Enchantment registry id, e.g. minecraft:sharpness; empty = a random applicable enchantment (level window applies)',
      'item.enchantLevelHelp': 'Enchantment level; fixed value or range',
      'item.variantFieldHelp': 'Field the variant is written to: GunId for guns, AmmoId for ammo, VariantId as the any-mod generic marker (1.21+ writes custom_data, 1.20.x writes the tag)',
      'item.source.id': 'Item id',
      'item.source.tag': 'Item tag (#)',
      'item.source.loot': 'Loot table',
      'item.remove': 'Remove',
      'item.up': 'Up',
      'item.down': 'Down',
      'item.count': 'Count',
      'item.count.single': 'Single (1)',
      'item.count.fixed': 'Fixed',
      'item.count.range': 'Range',
      'item.to': 'to',
      'item.weight': 'Weight',
      'item.weightHelp': '0 = temporarily disabled',
      'item.note': 'Note',
      'item.notePh': 'display name',
      'item.noteHelp': 'Display note: shown in the probability table instead of the raw id; ignored by the game',
      'item.enchant': 'Enchant',
      'item.enchant.none': 'None',
      'item.enchant.any': 'Any enchant',
      'item.enchant.custom': 'Custom',
      'item.enchantId': 'Enchantment id',
      'item.enchantLevel': 'Level',
      'item.enchantLevel.fixed': 'Fixed',
      'item.enchantLevel.range': 'Range',
      'item.variant': 'Variant (TACZ / generic)',
      'item.variantHelp': 'e.g. tacz:ak47 → 1.21+ writes components.minecraft:custom_data, 1.20.x writes tag: {GunId:"..."}; price key is id#variant',
      'item.variantField': 'Variant field',
      'item.convertForm': 'Convert to this version\u2019s form',
      'item.convertFormHint': 'Moves identity data between the known mod shapes: TACZ guns (GunId), summon crates (BlockEntityTag \u21c4 block_entity_data), SlashBlade (bladeState \u21c4 slashblade:blade_state). The NBT side accepts SNBT strings as well as JSON objects.',
      'item.nbt': 'Raw NBT tag (advanced)',
      'item.nbtHelp': 'SNBT or JSON object, e.g. {GunId:"tacz:ak47"}',
      'item.adv': 'Advanced data (Raw NBT / Data Components)',
      'item.advFilled': 'filled',
      'item.copy': 'Copy',
      'item.hiddenAdvEnchant': 'Enchant',
      'item.hiddenAdvTacz': 'TACZ',
      'item.hiddenAdvNbt': 'NBT',
      'item.hiddenAdvHint': 'These fields need the top-bar "Advanced" toggle to be editable (click to enable)',
      'item.pasteItems': 'Paste items',
      'item.pasteTitle': 'Paste items (into this pool)',
      'item.pastePh': 'JSON object/array, or one item id per line (e.g. minecraft:stone); or paste /csbox nbt hand output from in-game chat directly (header/copy-button lines are auto-ignored; if truncated, use the chat copy button).',
      'item.copied': 'Item JSON copied',
      'item.components': 'Data Components (JSON)',
      'item.componentsHelp': 'e.g. {"minecraft:enchantments":{"minecraft:power":5}}',

      'tacz.title': 'TACZ-specific fields',
      'tacz.tutorialBtn': 'TACZ import tutorial',
      'tacz.tutorialTitle': 'TACZ gun/ammo import tutorial',
      'tacz.tutorial': '<ol>' +
        '<li>Turn on the "TACZ-specific fields" switch (auto mode: 1.21.1 / Forge 1.20.1 are on).</li>' +
        '<li>Click "+ Add item" in a pool, source = <b>Item ID</b>, and enter the gun/ammo id:' +
        '<ul><li>gun: <code>tacz:modern_kinetic_gun</code></li>' +
        '<li>ammo: <code>tacz:ammo</code></li></ul></li>' +
        '<li>Fill in the "TACZ variant":' +
        '<ul><li>gun: keep the variant field <code>GunId</code>, e.g. <code>tacz:ak47</code></li>' +
        '<li>ammo: switch the variant field to <code>AmmoId</code>, e.g. <code>tacz:556x45</code></li></ul></li>' +
        '<li>Advanced: paste the raw NBT instead — ' +
        '<code>{GunId:"tacz:ak47"}</code> (or <code>{AmmoId:"tacz:556x45"}</code>).</li>' +
        '<li>The price table auto-creates <code>id#variant</code> keys (e.g. ' +
        '<code>tacz:modern_kinetic_gun#tacz:ak47</code>); fill in Armory Points.</li>' +
        '<li><b>26.x defaults to no #variant keys</b>: data falls back to the plain id ' +
        'with a hint; you may force the switch on, but server acceptance depends on your pack.</li>' +
        '<li>Download <code>box-name.json</code> and <code>_prices.json</code> into ' +
        '<code>config/csbox/</code> (one _prices.json for the server), then run ' +
        '<code>/csbox reload</code> in-game.</li>' +
        '<li>Reference pack: <code>compat-packs/tacz-pack/</code> in this repository.</li>' +
        '</ol>',
      'tacz.help': 'Show TACZ variant / raw NBT inputs on items and allow id#variant price keys. Auto follows the selected version; the switch can force enable/disable.',
      'tacz.state.auto': 'Auto',
      'tacz.state.yes': 'version supports variant keys',
      'tacz.state.no': 'version lacks variant keys',
      'tacz.state.on': 'Enabled',
      'tacz.state.off': 'Disabled',
      'tacz.tip': 'Click cycles: auto / enabled / disabled',

      'prices.title': 'Price table (_prices.json)',
      'prices.help': 'Every id item in the pools MUST be priced (an unpriced id makes the box refuse to load and is never sold). The same id shares one global price. A price can be fixed (1500) or a range (1500-3000): range prices are sampled per terminal offer / recycle.',
      'econ.title': 'Odds & value check',
      'econ.summary': '{n} priced · {u} unpriced',
      'econ.colGrade': 'Grade',
      'econ.colChance': 'Chance',
      'econ.colItems': '{n} items',
      'econ.colEV': 'Expected value',
      'econ.total': 'EV per open',
      'econ.recycle': 'recycle EV',
      'econ.note': 'Range prices at midpoint; unpriced items count as 0; recycle = weighted sum of per-item ceil(price × 90%). In-game odds are server-authoritative.',
      'econ.warnAllUnpriced': 'Every id item is unpriced — expected value is 0',
      'econ.warnSomeUnpriced': '{n} item(s) unpriced, not counted in the EV',
      'econ.warnGradeUnpriced': 'Grade {grade}: all items unpriced, rolling it yields 0',
      'econ.warnEmpty': 'All grades are empty — nothing can be rolled',
      'econ.warnNoWeight': 'random weights are empty/zero: the box cannot be opened — give at least one grade a positive weight',
      'prices.key': 'Item key',
      'prices.price': 'Price (armory points)',
      'prices.recycle': 'Recycle (×90%, ceil)',
      'prices.state': 'Status',
      'prices.state.priced': 'Priced',
      'prices.state.default': 'Unpriced (load error)',
      'prices.state.extra': 'Extra key',
      'prices.variantUnsupported': '#variant keys unsupported here',
      'prices.addKey': '+ Add extra key',
      'prices.addKeyPh': 'e.g. minecraft:emerald or id#variant',
      'prices.priceHelp': 'Armory Points: fixed 1500 or range 1500-3000 (inclusive, exported as [1500, 3000]); pool ids must be priced — empty makes the box fail to load',
      'prices.addKeyHelp': 'Manually add a price key (price items outside the pools): ns:path or ns:path#variant',
      'prices.remove': 'Remove',
      'prices.paste': 'Batch import',
      'prices.pasteTitle': 'Batch import prices',
      'prices.pastePh': 'One key<Tab|space>price per line, e.g. minecraft:emerald 4500 or minecraft:golden_apple 400-600; or paste _prices.json content ([min,max] supported).',
      'prices.importCrates': 'Import crate JSONs',
      'prices.crateTitle': 'Import from crate / terminal JSONs',
      'prices.crateFiles': 'Choose files (multi-select)',
      'prices.crateHint': 'Paste or pick one or more crate/terminal JSON documents (several files can be pasted back to back; _prices.json is accepted too). The editor extracts pool item keys and legacy inline prices: existing table prices win, duplicate prices for one key are averaged; #tag / loot_table entries cannot be priced and are skipped.',

      'preview.boxTab': 'Box JSON',
      'preview.pricesTab': 'Price table JSON',
      'preview.download': 'Download',
      'preview.downloadAll': 'Download all',
      'preview.copy': 'Copy',
      'preview.compact': 'Compact output (omit defaults)',
      'view.json': 'JSON preview',
      'view.prob': 'Probabilities',
      'common.sep': '; ',
      'view.switch': 'Preview view switch',
      'prob.title': 'Drop probability table',
      'prob.item': 'Item',
      'prob.inGrade': 'In-grade',
      'prob.overall': 'Overall',
      'prob.disabled': '(weight 0, disabled)',
      'prob.emptyGrade': 'No items in this tier: a roll landing here falls back to a lower grade',
      'prob.unopenable': 'All random weights are 0: the game rejects this box (cannot be opened)',
      'prob.note': 'Overall = grade weight share × in-grade item weight share (matches the in-game OddsCalculator); empty tiers fall back to a lower grade in-game.',
      'preview.copied': 'Copied to clipboard',
      'preview.copyFailed': 'Copy failed: select the text manually',

      'validate.title': 'Validation',
      'validate.ok': 'No issues',
      'validate.errors': '{n} error(s)',
      'validate.warns': '{n} warning(s)',
      'validate.infos': '{n} info',
      'validate.jump': 'Click to locate the field',

      'v.fileNameRequired': 'File name must not be empty (it becomes the box id)',
      'v.fileNameChars': 'File name has invalid characters: lowercase letters, digits, _ . / - only',
      'v.nameRequired': 'Display name must not be empty',
      'v.badType': 'Unknown type (expected csbox or terminal)',
      'v.terminalNoKey': 'Terminals must not declare a key field',
      'v.badDrop': 'drop must be a number 0.0–1.0',
      'v.badIcon': 'icon integer must be 0 – 2147483647 (read as a Java int in-game)',
      'v.iconModelUnsupported': 'This version cannot render ns:path model-id icons (26.x only); it falls back to the default look — use an integer CustomModelData instead',
      'v.badRandom': 'random must be exactly 5 integers 0–10000',
      'v.randomDefault': 'random empty/zero: the box will be un-openable (needs one positive weight)',
      'v.badEntity': 'entity should be ids, or alternating [id, chance] pairs, chance 0–1',
      'v.badEntityId': 'Entity id should be ns:path (e.g. minecraft:zombie)',
      'v.entityDanglingRate': 'Rate without an entity id: it exports as a bare number the game ignores/errors on (add the id or remove the number)',
      'v.requiresEmpty': 'requires contains an empty entry (comma separated)',
      'v.badDiscount': 'discount must be a number 0.0–1.0',
      'v.badStock': 'stock must be an integer >= -1',
      'v.badMaxPer': 'max_per_player must be an integer >= -1',
      'v.badCooldown': 'cooldown_seconds must be an integer >= 0',
      'v.badPityGrade': 'pity.grade must be one of consumer/industrial/mil_spec/restricted/classified (a custom tier id in custom-tier mode)',
      'v.badPityEvery': 'pity.every must be an integer >= 2',
      'v.pityHalfFilled': 'Pity is half-filled: both grade and every are required, otherwise the whole pity is dropped on export',
      'v.tooManyKeys': 'More than 8 keys configured: the game syncs only the first 8',
      'v.badKeyId': 'keys contains an invalid key id (expected ns:path)',
      'v.badWear': 'wear endpoints must be numbers between 0.0 and 1.0',
      'v.badWearRange': 'wear max is below min: export collapses max onto min (the range becomes a fixed point)',
      'v.badBonus': 'bonus.chance must be a number between 0.0 and 1.0',
      'v.badFishing': 'fishing_rate must be a number between 0.0 and 1.0',
      'v.badAnnounce': 'announce_above must be a tier number >= 0 when numeric',
      'v.announceOff': 'announce_above = 0: server-wide announce is off',
      'v.announceLevelHigh': 'announce_above = {level} exceeds the tier count ({n}): no drop can ever trigger the announce',
      'v.badAnnounceId': 'announce_above "{id}" is not a valid tier id (legacy five ids or a custom tier id)',
      'v.badIso': 'The window must be ISO-8601 WITH a timezone (Z or ±HH:MM), e.g. 2026-12-24T00:00:00+08:00 — the game logs an error and ignores it otherwise',
      'v.windowReversed': 'available_from is after available_until: the window is permanently closed',
      'v.badOpenCost': 'open_cost must be an integer >= 0',
      'v.badSoundId': 'sound should be an ns:path sound registry id (invalid ids play the default sound)',
      'v.badUpgradeTarget': 'upgrade.target "{id}" is not a valid box id (lowercase letters, digits, _ . / -)',
      'v.badUpgradeConsume': 'upgrade.consume must be an integer >= 1',
      'v.badNegRounds': 'negotiation.rounds must be an integer >= 0',
      'v.negRoundsClamped': 'negotiation.rounds above 5 clamps to 5 in-game',
      'v.badNegTimeout': 'negotiation.timeout_minutes must be an integer >= 0',
      'v.badNegBias': 'negotiation.price_bias must be between -0.9 and 9.0',
      'v.tooManyTiers': 'grades exceeds 64 tiers: the game refuses to load the file (max 64)',
      'v.tierIdRequired': 'Tier {n} is missing its id: the game skips that tier',
      'v.tierDup': 'Duplicate tier id "{id}": the game skips duplicate tiers',
      'v.tierWeight': 'Tier weight must be an integer 0-10000 (0 = the tier never rolls)',
      'v.tierColor': 'Tier color must be #RRGGBB (invalid colors error in-game and fall back to white)',
      'v.tierStock': 'Tier stock must be an integer >= 0',
      'v.randomIgnoredCustom': 'Custom tiers are active: the random five-slot weights are ignored (weights live in each tier card)',
      'v.gradeEmpty': '"{grade}" is empty: this tier has no items',
      'v.allGradesEmpty': 'All grades are empty: the box will drop nothing',
      'v.itemSourceRequired': 'item {n} is missing a source (one of id / tag / loot_table)',
      'v.badItemId': 'item id should look like ns:path',
      'v.tagNeedsHash': 'tag must start with # (plain NBT belongs in "Raw NBT tag")',
      'v.badLootTable': 'loot table should look like ns:path',
      'v.badCount': 'count must be an integer >= 1, or a [min,max] range',
      'v.badWeight': 'weight must be an integer >= 0',
      'v.badEnchantLevel': 'enchant level must be an integer >= 1 or a range',
      'v.badVariant': 'variant should look like ns:path (e.g. tacz:ak47)',
      'v.variantConflict': 'TACZ variant and raw NBT tag cannot both be set',
      'v.badComponents': 'components is not a valid JSON object',
      'v.badComponentKey': 'Component key "{key}" is not an ns:path id',
      'v.entityDataMissingId': 'block_entity_data/entity_data is missing the string "id" member — vanilla drops the whole component (preview/summon behavior breaks)',
      'v.customDataVariantHint': 'custom_data carries variant marker {field}={value}: make sure _prices.json has the matching "id#variant" key (/csbox nbt hand prints one)',
      'v.badTag': 'NBT tag cannot be parsed (SNBT should start with {)',
      'v.badTagSnbt': 'tag SNBT syntax error: {msg}',
      'v.badPriceKey': 'price key should be ns:path or ns:path#variant',
      'v.badPriceValue': 'price must be a fixed non-negative integer (1500) or a range (1500-3000, min<=max; max 2147483647)',
      'v.unpricedItem': 'Unpriced: this id has no entry in _prices.json — the box fails to load (never sold, recycles 0); add a price',
      'v.unknownItem': '"{id}" is not in the synced game list — check for typos or mods not in the pack',
      'v.unknownEntity': 'Entity "{id}" is not in the synced game list — check the spelling',
      'v.unknownPriceKey': 'Price key "{id}" is not in the synced game list — check the spelling',
      'v.variantUnsupported': 'This version does not support #variant keys: falls back to plain id',
      'v.componentsIgnored': 'Components are ignored on 1.20.1; use Raw NBT tag instead',

      'toast.newDone': 'New empty box created',
      'toast.fileCreated': 'New draft created',
      'toast.fileDuplicated': 'Draft duplicated',
      'toast.fileDeleted': 'Draft deleted',
      'toast.fileRenamed': 'Renamed to "{name}"',
      'toast.importBox': 'Imported box: {file}',
      'toast.importPrices': 'Merged price table ({n} entries)',
      'toast.migrated': 'Migrated {n} legacy price(s) into the table (averaged on conflict, existing wins)',
      'toast.ignoredBadPrice': 'Ignored {n} invalid price(s) (negative/decimal/non-number)',
      'toast.invalidJson': 'Invalid JSON: {err}',
      'toast.unknownType': 'Could not detect file type (box vs price table)',
      'toast.legacyImported': 'Imported {file} as legacy: migrated {n} price(s), detected as {type}, exported in the new format',
      'toast.legacyImportedNoPrice': 'Imported {file} as legacy (no inline price), detected as {type}, exported in the new format',
      'toast.legacyWeightsReversed': 'Legacy reversed grade weights detected and auto-reversed (Ctrl+Z to undo)',
      'toast.legacyNotBox': 'Legacy import only accepts box/terminal config JSON (with grade1-5 pools); use regular Import for price tables',
      'toast.example': 'Example loaded: {name}',
      'toast.saved': 'State auto-saved locally',
      'toast.pastedItems': '{n} item(s) pasted',
      'toast.pastedItemsWithKeys': '{n} item(s) pasted and {keys} variant price key(s) added (0 = placeholder, edit to the real price)',
      'toast.itemConverted': 'Form converted (moved: {keys})',
      'toast.itemConvertNone': 'Nothing convertible: needs a JSON-object tag or components with a known mod key',
      'toast.pastedPrices': '{n} price(s) imported',
      'toast.pasteBad': '{n} line(s) could not be parsed, skipped',
      'toast.crateImportNone': 'No recognizable crate / price-table JSON found (crates need grade1~grade5 pools)',
      'toast.crateBadDocs': '{n} fragment(s) could not be parsed as JSON, skipped',
      'toast.crateImportedBoxes': '{n} crate document(s) scanned',
      'toast.crateImportedPriced': '{n} key(s) priced',
      'toast.crateImportedPriceRows': '{n} price-table entry(ies) merged',
      'toast.crateImportedEmpty': '{n} key(s) added unpriced',
      'toast.crateImportedKept': '{n} key(s) kept their existing price',
      'toast.crateFilesLoaded': '{n} file(s) read',
      'toast.handTruncated': '/csbox nbt hand output was truncated — click "copy full JSON" in chat and paste again',
      'toast.linkCopied': 'Share link copied to clipboard',
      'toast.linkTooLong': 'Link is long ({n} chars); if it fails, use "Download all" instead',
      'toast.saveFailed': 'Failed to save state (storage unavailable or full); changes may be lost on refresh',
      'toast.linkLoaded': 'Restored from share link (Ctrl+Z reverts the overwrite)',
      'toast.packImported': 'Imported {n} box file(s) from the game config/csbox',
      'toast.packPrices': 'merged {n} price row(s)',
      'toast.packFailed': 'Failed to decode the config link; opened a blank editor',
      'toast.packUnsupported': 'This browser cannot decompress the link (DecompressionStream required); opened a blank editor',
      'toast.packNone': 'No importable box configs in the link',
      'toast.packDup': 'This link was already imported — no duplicate drafts created',
      'toast.packOverwrote': 'overwrote {n} file(s) that differ from the link',
      'toast.packKept': 'kept {n} as separate draft(s)',
      'swap.title': 'Game file differs',
      'swap.hint': '"{name}" has changed in the game since this link:',
      'toast.workspaceEmpty': 'Workspace is empty — nothing to share',
      'toast.workspaceCopied': 'Workspace link copied (includes all drafts)',
      'toast.workspaceBad': 'Workspace link is invalid or corrupted; opened a blank editor',
      'toast.workspaceDup': 'All drafts from this workspace link were already imported',
      'toast.workspaceImported': 'Imported {n} draft(s) from the share link',
      'toast.workspaceTooLong': 'Too many drafts: link length {n} exceeds the browser limit; remove drafts or use export files',
      'toast.wsUnsupported': 'This browser cannot compress share links (CompressionStream required)',
      'toast.packBroken': '{n} broken JSON file(s) opened in the import box to fix; fixed files are saved as new drafts',
      'toast.packItems': 'Synced {n} game items into the item autocomplete (stored in this browser)',
      'toast.packEntities': 'Synced {n} entity ids into the entity autocomplete',
      'toast.advancedOn': 'Advanced mode enabled',
      'toast.notFound': 'File not found',

      'import.title': 'Paste JSON to import',
      'import.placeholder': 'Paste a box JSON or _prices.json content… (legacy inline price is auto-migrated)',
      'import.do': 'Import',
      'import.cancel': 'Cancel',
      'app.importLegacy': 'Legacy Import',
      'legacy.title': 'Legacy import (pre-v2.0.1)',
      'legacy.hint': 'Paste a pre-v2.0.1 box/terminal JSON (items may carry an inline price) — no file name needed; "Choose file" carries the file name automatically, so a legacy terminal.json is recognized as a terminal and its key is dropped. Prices migrate to _prices.json; export always uses the current-version format.',
      'legacy.fileBtn': 'Choose file',
      'legacy.do': 'Legacy Import',
      'legacy.cancel': 'Cancel',
      'type.terminal': 'terminal',
      'type.csbox': 'crate',
      'paste.cancel': 'Cancel',
      'paste.do': 'OK',
      'tutorial.close': 'Close',

      'help.tutorialTitle': 'Configuration tutorial',
      'help.tutorial': '<p>Three steps: <b>import a bundled example (Examples)</b> → edit tiers and items → fill prices on the Prices page, then <b>Download All</b> and put both files into the game\'s <code>config/csbox/</code> folder — run <code>/csbox reload</code> in-game to apply.</p>' +
        '<ul>' +
        '<li><a href="https://gitee.com/hou-xiangling/CS2-Box/tree/main/docs/tutorials" target="_blank" rel="noopener">Open the online illustrated tutorial (Gitee — same link as in-game /csbox help)</a>: bilingual zh/en for every version, latest v2.0.3.</li>' +
        '<li>In game, <code>/csbox help</code> also prints a clickable tutorial link.</li>' +
        '<li>Want an AI to draft a crate for you? Use the "AI Prompt" toolbar button and paste the prompt to any AI assistant.</li>' +
        '<li>AI / CLI users: the prompt ships with an offline self-checker (<a href="https://wikkd.github.io/CS2-Box/cli/csgo-box-validate.mjs" target="_blank" rel="noopener">download csgo-box-validate.mjs</a>, run with node — usage in the prompt window).</li>' +
        '</ul>',
      'toast.promptCopied': 'Prompt copied — paste it to your AI assistant',
      'prompt.title': 'AI config prompt',
      'prompt.hint': 'Copy the whole prompt below and send it to any AI assistant (ChatGPT / Claude / a local model — anything works): it will probe your game environment and version first, then draft crates in CS2-Box format (assistants with file access will read your mods folder and existing price table directly). The prompt also carries the online tutorial link and an offline self-check command. Paste each of the two JSON blocks from the reply back here via Import to keep editing.',
      'prompt.copy': 'Copy prompt',
      'prompt.close': 'Close',
      'prompt.text': 'You are the config assistant for the Minecraft mod "CS2-Box". Probe my game environment FIRST (see below), then produce ready-to-use configs for my request. The final answer must contain, in order: (1) a one-line environment summary (version line + loader, key content mods, price-table reuse), (2) the box JSON code block, (3) the unified price-table JSON code block.\n' +
        '\n' +
        '## Step 1: probe the environment (never write blind)\n' +
        '- With file/shell access (IDE / CLI agents):\n' +
        '  1. Locate the game instance (.minecraft or the modpack root); read the mods/ jar names plus mods.toml / fabric.mod.json to determine the loader and MC version.\n' +
        '  2. List the installed content mods (TACZ, PointBlank, Epic Fight, SlashBlade, Twilight Forest, ...) — every item id and every requires entry MUST come from mods actually installed; never invent ids.\n' +
        '  3. Read config/csbox/_prices.json if it exists: keep existing prices untouched, only add prices for new ids, matching the existing key style.\n' +
        '  4. Check the existing boxes in config/csbox/ and avoid box_id collisions.\n' +
        '- Without file access: ask me three questions first — MC version + loader, which content mods are installed, whether to reuse the existing price table; wait for my answers before writing.\n' +
        '- If probing is inconclusive, fall back to the safest form: plain-id items + plain-id prices (works on every version).\n' +
        '\n' +
        '## Version capability cheat sheet (pick the syntax per probe result)\n' +
        '- 26.x (26.1.2 / 26.2, any loader): use "components" data components; icon may be an "ns:path" item-model id; TACZ #variant price keys are NOT supported.\n' +
        '- 1.21.1 (NeoForge / Fabric): components AND TACZ #variant keys both work; icon only accepts an integer CustomModelData.\n' +
        '- Forge 1.20.1 / 1.18.2: use legacy NBT "tag" for item extras; TACZ #variant keys work; icon only an integer CustomModelData.\n' +
        '\n' +
        '## File locations\n' +
        '- Box: config/csbox/<box_id>.json. The box_id is the file name (minus .json); only lowercase letters, digits and _ . / - are allowed.\n' +
        '- Price table: config/csbox/_prices.json. One global file shared by every box.\n' +
        '\n' +
        '## Common box fields (all optional, include as needed)\n' +
        '- name: display name, may carry a "#RRGGBB " color prefix (e.g. "#FF5555 Weapon Vendor").\n' +
        '- type: "csbox" (regular crate, default, may be omitted) or "terminal" (players buy items with money). Terminals must NOT declare a key field.\n' +
        '- key: key item id required to open (e.g. "csgobox:csgo_key1" golden key; "minecraft:air" = keyless).\n' +
        '- drop: entity drop chance 0.0-1.0 (empty = mod default).\n' +
        '- entity: drop sources as a flat alternating list, e.g. ["minecraft:zombie", 0.5, "minecraft:skeleton"] (an id may be followed by its own chance; omitted = use drop).\n' +
        '- Tiers (pick ONE style):\n' +
        '  - Legacy: random:[w1,w2,w3,w4,w5] (weights for grade1..grade5, explicit 0 = tier skipped) plus grade1..grade5 item arrays.\n' +
        '  - Custom: grades:[{"id":"tier1","name":"Common","color":"#9DA2A6","weight":60,"items":[...]},...] (id defaults to tier1..N, weight defaults to 1, optional stock; the custom array replaces the legacy style entirely).\n' +
        '- icon: integer = CustomModelData; "ns:path" = item-model id (rendered directly on 26.x).\n' +
        '- requires: array of required mod ids (e.g. ["tacz"]; the whole box is skipped when the mod is missing).\n' +
        '- pity: {"grade":"tier5","every":50,"first_open":true} (guarantee: force the tier after 50 opens without it; every >= 2; first_open = the very first open is forced).\n' +
        '- Others: wear:[0.0,1.0] wear range; open_cost points per open; upgrade:{"target":"other_box_id","consume":9} upgrade crafting; bonus:{"chance":0.1,"mode":"double"}; hide_odds hides chance lines; allow_bulk disables bulk opening; keys:[extra key ids]; negotiation:{"rounds":3,"timeout_minutes":60,"price_bias":-0.2} terminal haggling.\n' +
        '- Terminal-only: discount; stock; max_per_player; cooldown_seconds; permission node.\n' +
        '\n' +
        '## Item entries (elements of items / gradeN arrays)\n' +
        '- Plain item: {"id":"minecraft:diamond","count":1,"weight":10,"note":"Diamond"}. count is a fixed number or [min,max]; weight is the in-tier weight (default 1); note is the display name in the probability table.\n' +
        '- Block tag: {"tag":"#minecraft:logs"}; loot table: {"loot_table":"minecraft:chests/simple_dungeon"}.\n' +
        '- Enchant: "enchant":true (random enchantments) or "enchant":{"id":"minecraft:sharpness","level":3} (level may be [min,max]).\n' +
        '- Data components (26.x): "components":{"minecraft:enchantments":{"minecraft:power":5}}.\n' +
        '- TACZ guns: {"id":"tacz:modern_kinetic_gun","tag":{"GunId":"tacz:ak47"}} (tag may also be the SNBT string "{GunId:\\"tacz:ak47\\"}" — both forms are accepted), ammo uses {"AmmoId":"tacz:556x45"}; the price key becomes "tacz:modern_kinetic_gun#tacz:ak47" (26.x does not support #variant keys by default). Gun/ammo ids follow the TACZ version actually installed — list them with --from-jar, never invent them.\n' +
        '\n' +
        '## Price table _prices.json\n' +
        '- Flat map: "minecraft:diamond": 1500 (fixed) or "minecraft:iron_ingot": [100, 300] (range; terminal quotes / recycling roll within it).\n' +
        '- Iron rule: EVERY item id used by a box must have a price here — one missing id rejects the whole box at load time.\n' +
        '\n' +
        '## Tutorial & self-check\n' +
        '- This prompt already carries every required rule — do NOT fetch the tutorial or unpack mod jars unless deeper worked examples are needed:\n' +
        '  https://gitee.com/hou-xiangling/CS2-Box/tree/main/docs/tutorials\n' +
        '- With shell access, grab the offline validator first (same rules as the web editor); it has three time-saving commands:\n' +
        '  curl -fsSL https://wikkd.github.io/CS2-Box/cli/csgo-box-validate.mjs -o csgo-box-validate.mjs\n' +
        '  node csgo-box-validate.mjs --schema                    # compact reference for every field (read before writing; never guess field names)\n' +
        '  node csgo-box-validate.mjs --catalog                   # baked common item / entity / key ids (with display names)\n' +
        '  node csgo-box-validate.mjs --from-jar mods/tacz-1.1.8.jar   # list every GunId/AmmoId/AttachmentId from the actually installed TACZ jar (no extraction)\n' +
        '- Self-check BEFORE answering: node csgo-box-validate.mjs <box>.json --prices _prices.json --version <probed version key>\n' +
        '  Paste the self-check output (or add --json for machine-readable results) after the two JSON blocks; without shell access skip it and remind the player to verify via the web editor Import.\n' +
        '\n' +
        '## Output requirements\n' +
        '1. Environment summary first, JSON after: version line + loader, key content mods, reused/new price-entry counts; ask when information is missing.\n' +
        '2. If my request is unclear, ask first: theme, tier count, value curve per tier, mob drops vs terminal, key or not.\n' +
        '3. Keep odds and value sensible: low tiers get big weights and cheap items, high tiers small weights and pricey items.\n' +
        '4. Self-check before answering: every item id exists in THAT MC version + the installed mods and is namespaced; every id is priced; the JSON is syntactically valid; the box_id characters are legal.\n' +
        '5. After the two JSON blocks add one deployment line: drop the files into config/csbox/ and run /csbox reload in-game (/csbox validate pre-checks them).\n' +
        '\n' +
        'My request: (describe your crate here, e.g. "a post-apocalyptic weapon terminal, four tiers, item prices 100-50000")',

      'example.title': 'Built-in examples',
      'example.load': 'Load',
      'example.close': 'Close',
      'example.compatTitle': 'Official compat-pack templates',
      'example.compatLoad': 'Import',
      'version.note': 'Version note',
    },
  };

  let lang = 'zh';

  function t(key, vars) {
    const d = dicts[lang] || dicts.zh;
    let s = d[key] !== undefined ? d[key] : (dicts.zh[key] !== undefined ? dicts.zh[key] : key);
    if (vars) {
      for (const k of Object.keys(vars)) {
        s = s.replace(new RegExp('\\{' + k + '\\}', 'g'), String(vars[k]));
      }
    }
    return s;
  }

  function setLang(l) {
    lang = l === 'en' ? 'en' : 'zh';
    document.documentElement.lang = lang === 'en' ? 'en' : 'zh';
  }

  return { t, setLang, get lang() { return lang; } };
})();