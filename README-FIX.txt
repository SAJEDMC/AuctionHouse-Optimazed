COMPLETE FIX — apply all files under modified/ on top of the project root.

1) build.gradle
   - MockBukkit upgraded: 4.0.0 → 4.116.3

2) Test classes restored to:
   plugin = MockBukkit.load(AuctionHouseOptimazed.class);

3) DELETE this file if it still exists in your repo:
   src/test/java/com/sajedmc/auctionhouse/TestPluginLoader.java

Then run:
  ./gradlew clean test shadowJar --no-daemon --stacktrace
