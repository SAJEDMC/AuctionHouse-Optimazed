Fix for MockBukkit "No jar file selected" / plugin load failures

Change:
  build.gradle — upgrade test dependency:
    org.mockbukkit.mockbukkit:mockbukkit-v1.21:4.0.0
  → org.mockbukkit.mockbukkit:mockbukkit-v1.21:4.116.3

Keep tests as:
  plugin = MockBukkit.load(AuctionHouseOptimazed.class);

4.0.0 has broken plugin classloader setup on both load(Class) and loadJar paths.
4.116.3 is the current release line for mockbukkit-v1.21.

Copy build.gradle into the project root (or only change the mockbukkit version line), then:
  ./gradlew clean test shadowJar --no-daemon --stacktrace
