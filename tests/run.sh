#!/bin/bash
# Signal-processing checks on a computer. Needs only a JDK.
set -e
cd "$(dirname "$0")/.."
O=out/test; rm -rf $O; mkdir -p $O
S=app/src/pl/heartsounds
J=app/libs/jump3r-1.0.5.jar
javac -nowarn -cp $J -d $O $S/{Biquad,Cfg,PcgDenoiser,HeartChain,Limiter,Wav,Render,Scope,Envelope,Analysis,Stats,BeatFilter,Mp3,Live}.java tests/DspTest.java tests/Eval.java tests/Irregular.java
java -cp $O:$J pl.heartsounds.DspTest $O
