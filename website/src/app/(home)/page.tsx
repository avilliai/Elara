import Link from 'next/link';
import {
  BookOpen,
  Download,
  Heart,
  Shield,
  Sparkles,
  Hammer,
  Brain,
  Gem,
  Terminal,
  Server,
} from 'lucide-react';
import { appVersion, gitConfig } from '@/lib/shared';

const RELEASE_BASE = `https://github.com/${gitConfig.user}/${gitConfig.repo}/releases/download/${appVersion}`;

const VER = appVersion.replace(/^v/, '');

const DOWNLOADS = [
  {
    mc: '1.21.11',
    loader: 'Fabric',
    java: 'Java 21',
    file: `elara-fabric-1.21.11-${VER}.jar`,
    note: '主线版本 · 需 Fabric API',
  },
  {
    mc: '1.21.1',
    loader: 'Fabric',
    java: 'Java 21',
    file: `elara-fabric-1.21.1-${VER}.jar`,
    note: '需 Fabric API',
  },
  {
    mc: '1.21.1',
    loader: 'NeoForge',
    java: 'Java 21',
    file: `elara-neoforge-1.21.1-${VER}.jar`,
    note: '已实测兼容灾变 / Relics / Curios · 支持可选 Photon2',
  },
  {
    mc: '1.20.1',
    loader: 'Fabric',
    java: 'Java 17',
    file: `elara-fabric-1.20.1-${VER}.jar`,
    note: '需 Fabric API',
  },
  {
    mc: '1.20.1',
    loader: 'NeoForge',
    java: 'Java 17',
    file: `elara-neoforge-1.20.1-${VER}.jar`,
    note: '适配 1.20.1 NeoForge 整合包',
  },
];

const FEATURES = [
  {
    icon: Sparkles,
    title: '双形态魔导书战斗',
    desc: '一形态晨星法师控场连段，二形态展开三本独立浮游魔导书与 30 格星穹领域，自带概率闪避反击与双能量持久化。',
    href: '/docs/combat-and-forms',
  },
  {
    icon: Shield,
    title: '妈妈模式协同保护',
    desc: '低血量满血再生与抗性、负面净化灭火及 3 秒免疫、坠落缓降、无缝疾跑加速，以及与死亡不掉落零冲突的原地救命复活。',
    href: '/docs/mom-mode',
  },
  {
    icon: Heart,
    title: '细腻的日常陪伴演出',
    desc: '水下自由潜泳渡气、睡前晚安吻与清晨早餐、牵手寻宝、坐怀摸头、背后互动、7 套双向对视与居家鸭子坐待机。',
    href: '/docs/companionship',
  },
  {
    icon: Gem,
    title: '6 格饰品栏与跨模组兼容',
    desc: '兼容 Artifacts 14.x、Relics、圣甲虫护符、Curios API、灾变 Curios 与 Trinkets，满配可正面迎战终局 Boss。',
    href: '/docs/accessories',
  },
  {
    icon: Hammer,
    title: '自主科技树、矿滤与建筑',
    desc: '自动挖铁烧锭做铁镐采钻石，整合包矿物分类过滤面板、11 类统一任务队列，内置现代泳池别墅与和风宅邸蓝图。',
    href: '/docs/survival-and-building',
  },
  {
    icon: Brain,
    title: '大模型、Mem0 记忆与语音',
    desc: '支持 OpenAI 兼容接口、Cloudflare/OpenAI 长期向量记忆与 Breeze TTS 有界语音队列，无密钥也能流畅使用 7,952 条自然离线台词。',
    href: '/docs/ai-and-memory',
  },
];

export default function HomePage() {
  return (
    <main className="flex-1">
      {/* Hero */}
      <section className="mx-auto max-w-5xl px-6 pt-16 pb-14 sm:pt-24 sm:pb-20">
        <div className="flex flex-col items-start gap-6">
          <div className="flex items-center gap-3">
            <img
              src="/icon.png"
              alt="Elara 图标"
              width={48}
              height={48}
              className="rounded-lg border border-fd-border bg-fd-card p-1 pixel-art"
            />
            <span className="inline-flex items-center rounded-md border border-fd-border bg-fd-secondary px-2.5 py-1 text-xs font-medium text-fd-secondary-foreground">
              当前发布：{appVersion}（1.21.11 / 1.21.1 / 1.20.1）
            </span>
          </div>

          <h1 className="max-w-3xl text-3xl font-bold tracking-tight text-fd-foreground sm:text-5xl sm:leading-[1.12] break-words">
            Elara：陪你冒险、战斗与建家的 AI Minecraft 同伴
          </h1>

          <p className="max-w-2xl text-base leading-relaxed text-fd-muted-foreground sm:text-lg">
            单包同时适配单人与多人服务器，集成双形态独立悬浮魔导书战斗、跨模组 6 格饰品兼容、妈妈模式保护、沉浸日常互动、高阶建筑蓝图与 Mem0 长期记忆。
          </p>

          <div className="flex flex-wrap items-center gap-3 pt-2">
            <Link
              href="/docs"
              className="inline-flex items-center gap-2 rounded-lg bg-fd-primary px-5 py-2.5 text-sm font-medium text-fd-primary-foreground transition-opacity hover:opacity-90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-fd-ring"
            >
              <BookOpen className="size-4" />
              阅读使用文档
            </Link>
            <a
              href={`https://github.com/${gitConfig.user}/${gitConfig.repo}/releases/tag/${appVersion}`}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-2 rounded-lg border border-fd-border bg-fd-card px-5 py-2.5 text-sm font-medium text-fd-foreground transition-colors hover:bg-fd-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-fd-ring"
            >
              <Download className="size-4" />
              前往 GitHub Releases 下载
            </a>
          </div>
        </div>
      </section>

      {/* Version Download Matrix */}
      <section className="border-t border-fd-border bg-fd-card/40">
        <div className="mx-auto max-w-5xl px-6 py-12">
          <div className="mb-6 flex flex-col gap-1 sm:flex-row sm:items-end sm:justify-between">
            <div>
              <h2 className="text-xl font-semibold tracking-tight text-fd-foreground">
                多版本快速下载（{appVersion}）
              </h2>
              <p className="text-sm text-fd-muted-foreground">
                按你的 Minecraft 版本与模组加载器选择对应成品包，单人与服务端通用。
              </p>
            </div>
            <Link
              href="/docs/getting-started"
              className="text-sm font-medium text-fd-primary hover:underline"
            >
              查看安装与前置说明
            </Link>
          </div>

          <div className="overflow-x-auto rounded-xl border border-fd-border bg-fd-card">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-fd-border bg-fd-muted/40 text-fd-muted-foreground">
                <tr>
                  <th className="px-4 py-3 font-medium">MC 版本</th>
                  <th className="px-4 py-3 font-medium">加载器</th>
                  <th className="px-4 py-3 font-medium">Java</th>
                  <th className="px-4 py-3 font-medium">说明</th>
                  <th className="px-4 py-3 text-right font-medium">下载</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-fd-border">
                {DOWNLOADS.map((item) => (
                  <tr key={item.file} className="hover:bg-fd-muted/20">
                    <td className="px-4 py-3 font-medium text-fd-foreground">{item.mc}</td>
                    <td className="px-4 py-3 text-fd-foreground">{item.loader}</td>
                    <td className="px-4 py-3 text-fd-muted-foreground">{item.java}</td>
                    <td className="px-4 py-3 text-fd-muted-foreground">{item.note}</td>
                    <td className="px-4 py-3 text-right">
                      <a
                        href={`${RELEASE_BASE}/${item.file}`}
                        className="inline-flex items-center gap-1.5 rounded-md border border-fd-border bg-fd-background px-3 py-1.5 text-xs font-medium text-fd-foreground transition-colors hover:bg-fd-accent"
                      >
                        <Download className="size-3.5" />
                        下载 JAR
                      </a>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      </section>

      {/* Feature Grid */}
      <section className="border-t border-fd-border">
        <div className="mx-auto max-w-5xl px-6 py-14">
          <div className="mb-8">
            <h2 className="text-xl font-semibold tracking-tight text-fd-foreground">
              核心系统一览
            </h2>
            <p className="mt-1 text-sm text-fd-muted-foreground">
              从战斗机制、日常交互到整合包兼容与多人部署，点击卡片进入对应专题文档。
            </p>
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {FEATURES.map((f) => {
              const Icon = f.icon;
              return (
                <Link
                  key={f.href}
                  href={f.href}
                  className="group flex flex-col gap-3 rounded-xl border border-fd-border bg-fd-card p-5 transition-colors hover:border-fd-primary/50 hover:bg-fd-accent/30 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-fd-ring"
                >
                  <div className="inline-flex size-9 items-center justify-center rounded-lg border border-fd-border bg-fd-background text-fd-primary">
                    <Icon className="size-4" />
                  </div>
                  <h3 className="text-base font-semibold text-fd-foreground">
                    {f.title}
                  </h3>
                  <p className="text-sm leading-relaxed text-fd-muted-foreground">
                    {f.desc}
                  </p>
                </Link>
              );
            })}
          </div>

          <div className="mt-8 grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Link
              href="/docs/multiplayer-and-bridge"
              className="flex items-center gap-4 rounded-xl border border-fd-border bg-fd-card p-5 transition-colors hover:border-fd-primary/50"
            >
              <div className="inline-flex size-9 shrink-0 items-center justify-center rounded-lg border border-fd-border bg-fd-background text-fd-primary">
                <Server className="size-4" />
              </div>
              <div>
                <h3 className="text-sm font-semibold text-fd-foreground">
                  多人服务器部署与 Eridanus QQ 桥接
                </h3>
                <p className="mt-0.5 text-xs text-fd-muted-foreground">
                  了解多人 @ 唤醒隔离、服主安全策略以及 OneBot v11 / HTTP API 联动配置。
                </p>
              </div>
            </Link>

            <Link
              href="/docs/commands"
              className="flex items-center gap-4 rounded-xl border border-fd-border bg-fd-card p-5 transition-colors hover:border-fd-primary/50"
            >
              <div className="inline-flex size-9 shrink-0 items-center justify-center rounded-lg border border-fd-border bg-fd-background text-fd-primary">
                <Terminal className="size-4" />
              </div>
              <div>
                <h3 className="text-sm font-semibold text-fd-foreground">
                  完整 /elara 命令速查手册
                </h3>
                <p className="mt-0.5 text-xs text-fd-muted-foreground">
                  包含召唤、饰品、任务队列、矿滤、建筑蓝图、RAG 调试与 Boss 压测全部指令。
                </p>
              </div>
            </Link>
          </div>
        </div>
      </section>

      {/* Footer */}
      <footer className="border-t border-fd-border py-8">
        <div className="mx-auto flex max-w-5xl flex-col items-start justify-between gap-4 px-6 text-xs text-fd-muted-foreground sm:flex-row sm:items-center">
          <div className="flex items-center gap-2">
            <img src="/icon.png" alt="" width={16} height={16} className="rounded-xs pixel-art" />
            <span>Elara — MIT License · Built with Fumadocs</span>
          </div>
          <div className="flex items-center gap-5">
            <Link href="/docs" className="hover:text-fd-foreground">
              文档首页
            </Link>
            <a
              href={`https://github.com/${gitConfig.user}/${gitConfig.repo}`}
              target="_blank"
              rel="noreferrer"
              className="hover:text-fd-foreground"
            >
              GitHub 仓库
            </a>
            <a
              href={`https://github.com/${gitConfig.user}/${gitConfig.repo}/releases`}
              target="_blank"
              rel="noreferrer"
              className="hover:text-fd-foreground"
            >
              全部版本
            </a>
          </div>
        </div>
      </footer>
    </main>
  );
}
