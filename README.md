# Overview

You ever played an adventure modpack and thought "I don't want to sit here sorting chests full of loot with unique NBT, I want to be out adventuring!"? I sure did, a lot.

So here's this mod. It adds a block that stores an infinite(technically 64 bit integer limit) amount of items. More importantly, it can handle **Functionally infinite item types**, so you can store as many enchanted gears and apotheosis gems as you want. Crafting recipe is early game. You will never worry about storage management ever again!

## Releases

Curseforge: https://www.curseforge.com/minecraft/mc-mods/simple-infinite-storage-block/

Modrinth: https://modrinth.com/mod/simple-infinite-storage-block

## Technical Caveats

The items are stored in an external sqlite database in the save folder, meaning it's capable of handling massive amount of unique items with no chance of chunkbanning players.

While the Infinite Storage Block allows IO, it **stops allowing other blocks from scanning its inventory once the amount of unique items is too high**(configurable). This is to prevent lag from other mods scanning too many unique items. Certain types of simple item insert and extract will still be possible even then.

High volume stress testing using test scripts are done, up to 1 million unique items. However real in game stress tests for IO efficiency not done yet. Will do later.

Neoforge 1.21.1 only for now. Will port to other version once stability is tested and proven in actual use.

## Disclaimer

AI generated code. I do my best to maintain quality, but no guarentees.