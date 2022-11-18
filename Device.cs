using System;
using System.Linq;

namespace CondorCCGUI{

    public class Device {
        private string name;
        private long? id;
        private string checksum;
        public string Name { 
           // get; set;
            get { return name; }
            set { name = value; }
        }
    
        public long? ID {
            //get; set;
             get { return id; }
             set { id = value; }
        }

        public string Checksum {
            //get; set;
             get { return checksum; }
             set { checksum = value; }
        }

       
    }

}