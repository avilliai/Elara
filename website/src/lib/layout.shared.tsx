import type { BaseLayoutProps } from 'fumadocs-ui/layouts/shared';
import { appName, appVersion, gitConfig } from './shared';

export function baseOptions(): BaseLayoutProps {
  return {
    nav: {
      title: (
        <span className="inline-flex items-center gap-2.5 font-semibold tracking-tight">
          <img
            src="/icon.png"
            alt="Elara"
            width={22}
            height={22}
            className="rounded-sm pixel-art"
          />
          <span>{appName}</span>
          <span className="text-xs font-normal text-fd-muted-foreground">
            {appVersion}
          </span>
        </span>
      ),
    },
    links: [
      {
        text: '使用文档',
        url: '/docs',
        active: 'nested-url',
      },
      {
        text: '快速上手',
        url: '/docs/getting-started',
      },
      {
        text: '饰品与灾变实测',
        url: '/docs/accessories',
      },
      {
        text: '命令手册',
        url: '/docs/commands',
      },
      {
        text: '下载 Release',
        url: `https://github.com/${gitConfig.user}/${gitConfig.repo}/releases/tag/${appVersion}`,
        external: true,
      },
    ],
    githubUrl: `https://github.com/${gitConfig.user}/${gitConfig.repo}`,
  };
}
