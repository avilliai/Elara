import { RootProvider } from 'fumadocs-ui/provider/next';
import type { Metadata } from 'next';
import './global.css';

export const metadata: Metadata = {
  metadataBase: new URL(
    process.env.VERCEL_PROJECT_PRODUCTION_URL
      ? `https://${process.env.VERCEL_PROJECT_PRODUCTION_URL}`
      : 'https://elara-docs.vercel.app',
  ),
  title: {
    default: 'Elara — 独立 AI Minecraft 联机同伴模组文档',
    template: '%s | Elara 文档',
  },
  description:
    'Elara 官方中文文档：支持 Minecraft 1.21.11 / 1.21.1 / 1.20.1（Fabric & NeoForge），涵盖双形态魔导书战斗、妈妈模式辅助、沉浸日常陪伴、跨模组饰品兼容、自主建筑与 Mem0 长期记忆。',
  icons: {
    icon: '/icon.png',
  },
};

export default function Layout({ children }: LayoutProps<'/'>) {
  return (
    <html lang="zh-CN" suppressHydrationWarning>
      <body className="flex flex-col min-h-screen overflow-x-clip">
        <RootProvider
          i18n={{
            locale: 'zh-CN',
            translations: {
              search: '搜索文档',
              searchNoResult: '未找到相关文档内容',
              toc: '本页目录',
              tocNoHeadings: '暂无目录',
              lastUpdate: '最后更新于',
              chooseLanguage: '选择语言',
              nextPage: '下一页',
              previousPage: '上一页',
              chooseTheme: '切换主题',
              editOnGithub: '在 GitHub 上编辑此页',
            },
          }}
        >
          {children}
        </RootProvider>
      </body>
    </html>
  );
}
