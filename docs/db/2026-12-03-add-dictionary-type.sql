-- 存量字典和未显式指定类型的字典默认设为普通。
ALTER TABLE `sys_dictionary`
    ADD COLUMN `type` VARCHAR(100) NOT NULL DEFAULT 'NORMAL' COMMENT '字典类型(BUILT_IN:内置,NORMAL:普通)' AFTER `desc`;
