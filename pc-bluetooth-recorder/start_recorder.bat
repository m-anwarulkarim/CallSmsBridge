@echo off
title Bridge Server - PC Bluetooth Call Recorder
if not exist "call_recordings" mkdir "call_recordings"
python pc_bluetooth_call_recorder.py
pause
