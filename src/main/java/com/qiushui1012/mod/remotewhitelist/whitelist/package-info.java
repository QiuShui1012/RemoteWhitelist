//#if MC < 1_18_02
//$$ @javax.annotation.ParametersAreNonnullByDefault
//#elseif MC < 26_01_02
//$$ @com.mojang.logging.annotations.FieldsAreNonnullByDefault
//$$ @com.mojang.logging.annotations.MethodsReturnNonnullByDefault
//$$ @javax.annotation.ParametersAreNonnullByDefault
//#else
@org.jspecify.annotations.NullMarked
//#endif
package com.qiushui1012.mod.remotewhitelist.whitelist;
