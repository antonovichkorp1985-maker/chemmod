with open('mod/src/main/java/io/github/antonovichkorp/chemmod/integration/create/ScrubberBlock.java', 'r', encoding='utf-8') as f:
    content = f.read()
# Replace all 'net.minecraft world.level' with 'net.minecraft.world.level'
content = content.replace('net.minecraft world.level', 'net.minecraft.world.level')
with open('mod/src/main/java/io/github/antonovichkorp/chemmod/integration/create/ScrubberBlock.java', 'w', encoding='utf-8') as f:
    f.write(content)
print('Import fixes applied')