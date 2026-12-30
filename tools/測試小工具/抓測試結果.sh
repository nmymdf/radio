#!/bin/bash
cd /home/claude/radio && git fetch -q --depth 1 origin +test-results:refs/remotes/origin/test-results && rm -rf /home/claude/tr && mkdir /home/claude/tr && git archive origin/test-results | tar -x -C /home/claude/tr; cat /home/claude/tr/BUILD.txt
cd /home/claude/tr && python3 -c "
from PIL import Image
import glob
fs=sorted(glob.glob('[0-9]*.png'))
W=Image.new('RGB',(1920,360*((len(fs)+2)//3)))
for i,f in enumerate(fs): W.paste(Image.open(f).convert('RGB').resize((640,360)),((i%3)*640,(i//3)*360))
W.save('sheet.png')"
