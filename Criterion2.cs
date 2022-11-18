using System.Collections.Generic; 
namespace CondorCCGUI{ 

    public class Criterion2    {
        public bool CaseSensitive { get; set; } 
        public string MatchOn { get; set; } 
        public string Quantifier { get; set; } 
        public List<Source> Sources { get; set; } 
    }

}