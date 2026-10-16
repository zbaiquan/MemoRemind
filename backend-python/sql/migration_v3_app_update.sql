-- ============================================
-- MemoRemind v3 迁移：App 版本更新策略（复用 sys_config 键值表，不新建版本表）
-- ============================================
-- 适用于 MySQL 8.0+
-- 说明：
--   1. 单用户 + 单版本发布流场景下，版本策略用键值对即可，无需 app_version 表。
--   2. 全部默认留空/关闭，保证「默认不强制、不锁死」；只有显式配置才生效。
--   3. 重复执行安全：已存在则保留原值（ON DUPLICATE KEY UPDATE 空操作）。

-- 必须显式声明客户端字符集：经 docker exec -i 管道执行时默认 latin1，
-- 不设置会导致中文 desc 双重编码乱码（v1.0.6 部署时实测踩坑）。
SET NAMES utf8mb4;

INSERT INTO `sys_config` (`config_key`, `config_value`, `config_desc`) VALUES
('app_latest_version',      '', 'App 最新版本号（如 1.0.6-rc1）；留空则客户端回退到 GitHub Release'),
('app_min_support_version', '', 'App 最低支持版本，低于它强制更新；留空=不强制（默认不锁死）'),
('app_update_title',        '', '更新弹窗标题；留空回退 GitHub Release 名'),
('app_update_content',      '', '更新说明文案；留空回退 GitHub Release 正文'),
('app_update_url',          '', 'APK 下载地址；留空回退 GitHub Release asset'),
('app_force_update',        '0', '强制更新总开关: 1-按最低版本强制, 0-一律可选更新（误配保险）')
ON DUPLICATE KEY UPDATE `config_desc` = VALUES(`config_desc`);
