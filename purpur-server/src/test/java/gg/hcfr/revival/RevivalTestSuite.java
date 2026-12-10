package gg.hcfr.revival;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeTags;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;
import org.junit.platform.suite.api.SuiteDisplayName;

/**
 * Every {@link RevivalTest} under {@code gg.hcfr.revival}, and the tests that ported Leaf patches bring
 * ({@code net.minecraft.network}, {@code net.minecraft.world.level}). Run with {@code ./gradlew :purpur-server:runRevivalTests}.
 */
@Suite
@SuiteDisplayName("RevivalPaper tests")
@SelectPackages({"gg.hcfr.revival", "net.minecraft.network", "net.minecraft.world.level"})
@IncludeTags("RevivalTest")
@ConfigurationParameter(key = "TestSuite", value = "RevivalTest")
public class RevivalTestSuite {
}
