.PHONY: build test run serve clean

build:
	sh scripts/build.sh

test: build
	java -cp build/classes:build/test-classes com.yubi.bond.TestRunner

# One command: compile, then run the end-to-end demo on data/ (about 15 s)
run: build
	java -cp build/classes com.yubi.bond.Main demo data out

serve: build
	java -cp build/classes com.yubi.bond.Main serve 8080

clean:
	rm -rf build out
