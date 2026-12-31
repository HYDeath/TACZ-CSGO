# TAB 里可以用的比赛占位符

插件提供这些 PlaceholderAPI 占位符。人不在比赛里时，它们都是空的。

| 占位符 | 内容 |
|---|---|
| `%csgo_kills%` | 击杀 |
| `%csgo_deaths%` | 阵亡 |
| `%csgo_assists%` | 助攻 |
| `%csgo_mvps%` | 当了几次本回合最佳 |
| `%csgo_team%` | `保卫者`、`潜伏者` 或 `观战` |
| `%csgo_alive%` | `存活` 或 `阵亡`，和屏幕上方的头像一样 |
| `%csgo_score_ct%` | 保卫者的比分 |
| `%csgo_score_t%` | 潜伏者的比分 |
| `%csgo_round%` | 第几回合（团队竞技没有回合，是空的） |
| `%csgo_in_match%` | `yes` 或 `no`，以前就有 |

只观战的人有队伍、比分和回合，没有击杀这些。金钱和谁带着 C4 **故意不提供**：TAB 列表双方都能看到。

## 需要装什么

- 代理（Velocity）：TAB。
- 比赛所在的子服：PlaceholderAPI 和 TAB-Bridge。占位符照上面的样子写，不用加前缀。

## 可以直接放进代理 TAB 配置的内容

下面按 TAB 6.3 的说明写（条件的两个结果叫 `true` 和 `false`）。旧版 TAB 的写法可能不同，改之前先看自己配置文件里已有的例子，并留一份备份。**这几段还没有在你们的服务器上试过。**

`config.yml`，把这几段加进已有的 `conditions:` 和 `placeholder-refresh-intervals:` 里：

```yaml
conditions:
  csgo_stats:
    conditions:
      - '%csgo_kills%!='
    true: " &f%csgo_kills% &7/ &f%csgo_deaths% &7/ &f%csgo_assists%  &6★%csgo_mvps%"
    false: ""
  csgo_dead:
    conditions:
      - '%csgo_alive%=阵亡'
    true: "&8✖ "
    false: ""
  csgo_score:
    conditions:
      - '%csgo_score_ct%!='
    true: "&9保卫者 %csgo_score_ct% &7: &c%csgo_score_t% 潜伏者  &7第 %csgo_round% 回合"
    false: ""

placeholder-refresh-intervals:
  default-refresh-interval: 500
```

`groups.yml`，名字后面显示 击杀 / 阵亡 / 助攻 和最佳次数，阵亡的人前面有一个叉：

```yaml
_DEFAULT_:
  tabprefix: "%condition:csgo_dead%"
  tabsuffix: "%condition:csgo_stats%"
```

已经有前缀或后缀的话，把 `%condition:…%` 接在原来的内容后面，不要整行替换。

比分可以放在列表最上面，写进 `header` 里的一行：

```yaml
    - "%condition:csgo_score%"
```

想让同队的人排在一起，在 `scoreboard-teams:` 的 `sorting-types:` 最前面加：

```yaml
    - "PLACEHOLDER:%csgo_team%:保卫者,潜伏者,观战"
```

再加下面这行，同队里击杀多的排前面：

```yaml
    - "PLACEHOLDER_HIGH_TO_LOW:%csgo_kills%"
```

数据每半秒更新一次，刷新间隔比 500 更小没有用。
