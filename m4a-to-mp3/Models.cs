using System;
using System.Collections.Generic;
namespace M4aToMp3
{
    [Serializable]
    public sealed class QueueEntry
    {
        public string InputPath;
        public string Status;
        public string OutputPath;
        public string ErrorText;
        public QueueEntry()
        {
            InputPath = ""; Status = "В очереди"; OutputPath = ""; ErrorText = "";
        }
    }
    [Serializable]
    public sealed class AppState
    {
        public List<QueueEntry> Items;
        public bool SaveNextToSource;
        public string OutputDirectory;
        public int Bitrate;
        public AppState()
        {
            Items = new List<QueueEntry>();
            SaveNextToSource = true; OutputDirectory = ""; Bitrate = 320;
        }
    }
    public sealed class ConvertTask
    {
        public int Index;
        public string InputPath;
        public string OutputDirectory;
        public bool SaveNextToSource;
        public int Bitrate;
    }
    public sealed class ConvertResult
    {
        public int Index;
        public string Status;
        public string OutputPath;
        public string ErrorText;
    }
}