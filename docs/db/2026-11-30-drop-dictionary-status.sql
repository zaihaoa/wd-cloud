-- 移除字典主表的启停状态。
ALTER TABLE `sys_dictionary`
    DROP COLUMN `status`;
