# Recipes to build, test and launch Brainless in a dev client/server.
# Run `just --list` to see them.

# Default: launch the game client
default: client

# Launch the Minecraft client with the mod loaded
client:
    ./gradlew runClient

# Launch the Minecraft server with the mod loaded
server:
    ./gradlew runServer

# Compile, process resources, check source hygiene and run tests
build:
    ./gradlew build

# Source hygiene and the JUnit tests (what CI and the pre-commit hook run)
check:
    ./gradlew check

# Run the JUnit tests only
test:
    ./gradlew test

# Delete build outputs
clean:
    ./gradlew clean

# Point git at the tracked pre-commit hook
hooks:
    git config core.hooksPath .githooks
